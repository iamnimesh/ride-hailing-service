package com.example.ridehailing.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.ridehailing.cancellation.CancellationFeePolicy;
import com.example.ridehailing.dto.BookRideRequest;
import com.example.ridehailing.dto.CancelRideResponse;
import com.example.ridehailing.dto.EndRideRequest;
import com.example.ridehailing.dto.EndRideResponse;
import com.example.ridehailing.dto.RideBookingResponse;
import com.example.ridehailing.dto.RideHistoryResponse;
import com.example.ridehailing.entity.Cab;
import com.example.ridehailing.entity.CarType;
import com.example.ridehailing.entity.Coupon;
import com.example.ridehailing.entity.Driver;
import com.example.ridehailing.entity.Ride;
import com.example.ridehailing.entity.RideStatus;
import com.example.ridehailing.entity.User;
import com.example.ridehailing.exception.InvalidDistanceException;
import com.example.ridehailing.exception.NoEligibleDriverException;
import com.example.ridehailing.exception.ResourceNotFoundException;
import com.example.ridehailing.exception.RideAlreadyCancelledException;
import com.example.ridehailing.exception.RideAlreadyCompletedException;
import com.example.ridehailing.matching.DriverCandidate;
import com.example.ridehailing.matching.DriverMatchingStrategy;
import com.example.ridehailing.pricing.SurgeMultiplierProvider;
import com.example.ridehailing.pricing.SurgeSnapshot;
import com.example.ridehailing.repository.DriverRepository;
import com.example.ridehailing.repository.RideRepository;
import com.example.ridehailing.repository.UserRepository;

@Service
public class RideService {

	private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

	private final UserRepository userRepository;
	private final DriverRepository driverRepository;
	private final RideRepository rideRepository;
	private final PricingService pricingService;
	private final CouponService couponService;
	private final SurgeMultiplierProvider surgeMultiplierProvider;
	private final DriverMatchingStrategy driverMatchingStrategy;
	private final CancellationFeePolicy cancellationFeePolicy;
	private final Clock clock;
	private final double searchRadiusKm;

	public RideService(UserRepository userRepository, DriverRepository driverRepository, RideRepository rideRepository,
			PricingService pricingService, CouponService couponService, SurgeMultiplierProvider surgeMultiplierProvider,
			DriverMatchingStrategy driverMatchingStrategy, CancellationFeePolicy cancellationFeePolicy, Clock clock,
			@Value("${ride.matching.radius-km:5}") double searchRadiusKm) {
		this.userRepository = userRepository;
		this.driverRepository = driverRepository;
		this.rideRepository = rideRepository;
		this.pricingService = pricingService;
		this.couponService = couponService;
		this.surgeMultiplierProvider = surgeMultiplierProvider;
		this.driverMatchingStrategy = driverMatchingStrategy;
		this.cancellationFeePolicy = cancellationFeePolicy;
		this.clock = clock;
		this.searchRadiusKm = searchRadiusKm;
	}

	@Transactional
	public RideBookingResponse book(BookRideRequest request) {
		Coupon coupon = couponService.findForBooking(request.couponCode());
		User user = userRepository.findById(request.userId())
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + request.userId()));

		List<DriverCandidate> nearby = findNearby(request.pickupLatitude(), request.pickupLongitude());
		SurgeSnapshot surge = surgeMultiplierProvider.quote(request.pickupLatitude(), request.pickupLongitude(),
				nearby.size());
		Driver driver = claimDriver(nearby, request.carType());
		User bookedUser = userRepository.findById(user.getId())
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + user.getId()));
		Cab cab = driver.getCab();

		CarType requestedCarType = request.carType();
		Ride ride = new Ride(bookedUser, driver, cab, requestedCarType, cab.getCarType(), requestedCarType,
				request.pickupLatitude(), request.pickupLongitude());
		ride.applySurge(surge.multiplier());
		if (coupon != null) {
			ride.applyCoupon(coupon.getCode(), coupon.getDiscountPercentage());
		}
		ride.recordBookedAt(clock.instant());
		return RideBookingResponse.from(rideRepository.save(ride));
	}

	@Transactional
	public EndRideResponse end(Long rideId, EndRideRequest request) {
		validateDistance(request.distanceKm());
		Ride ride = rideRepository.findById(rideId)
				.orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));
		ensureOngoing(ride);

		BigDecimal baseFare = pricingService.calculateFare(ride.getPricingCarType(),
				BigDecimal.valueOf(request.distanceKm()));
		BigDecimal surgedFare = baseFare.multiply(ride.getSurgeMultiplier()).setScale(2, RoundingMode.HALF_UP);
		DiscountedFare discountedFare = applyDiscount(surgedFare, ride.getDiscountPercentage());
		Long driverId = ride.getDriver().getId();
		if (rideRepository.completeIfOngoing(rideId, request.distanceKm(), discountedFare.finalFare()) == 0) {
			throw conflictFor(rideRepository.findById(rideId)
					.orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId)));
		}
		releaseDriver(driverId);
		Ride completed = rideRepository.findById(rideId)
				.orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));
		return EndRideResponse.from(completed, discountedFare.originalFare(), discountedFare.discountAmount());
	}

	@Transactional
	public CancelRideResponse cancel(Long rideId) {
		Ride ride = rideRepository.findById(rideId)
				.orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));
		ensureOngoing(ride);

		Instant cancelledAt = clock.instant();
		BigDecimal fee = cancellationFeePolicy.calculateFee(ride.getBookedAt(), cancelledAt);
		Long driverId = ride.getDriver().getId();
		if (rideRepository.cancelIfOngoing(rideId, fee) == 0) {
			throw conflictFor(rideRepository.findById(rideId)
					.orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId)));
		}
		releaseDriver(driverId);
		return new CancelRideResponse(rideId, RideStatus.CANCELLED, fee);
	}

	private DiscountedFare applyDiscount(BigDecimal originalFare, BigDecimal discountPercentage) {
		if (discountPercentage == null) {
			return new DiscountedFare(originalFare, BigDecimal.ZERO.setScale(2), originalFare);
		}
		BigDecimal retained = BigDecimal.ONE.subtract(discountPercentage.divide(ONE_HUNDRED, 8, RoundingMode.HALF_UP));
		BigDecimal finalFare = originalFare.multiply(retained).setScale(2, RoundingMode.HALF_UP);
		if (finalFare.signum() < 0) {
			finalFare = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
		}
		BigDecimal discountAmount = originalFare.subtract(finalFare).setScale(2, RoundingMode.HALF_UP);
		return new DiscountedFare(originalFare, discountAmount, finalFare);
	}

	@Transactional(readOnly = true)
	public List<RideHistoryResponse> historyForUser(Long userId) {
		if (!userRepository.existsById(userId)) {
			throw new ResourceNotFoundException("User not found: " + userId);
		}
		return rideRepository.findByUser_IdOrderByIdDesc(userId).stream()
				.map(RideHistoryResponse::from)
				.toList();
	}

	@Transactional(readOnly = true)
	public List<RideHistoryResponse> historyForDriver(Long driverId) {
		if (!driverRepository.existsById(driverId)) {
			throw new ResourceNotFoundException("Driver not found: " + driverId);
		}
		return rideRepository.findByDriver_IdOrderByIdDesc(driverId).stream()
				.map(RideHistoryResponse::from)
				.toList();
	}

	private void releaseDriver(Long driverId) {
		Driver driver = driverRepository.findById(driverId)
				.orElseThrow(() -> new ResourceNotFoundException("Driver not found: " + driverId));
		driver.markAvailable();
	}

	private void ensureOngoing(Ride ride) {
		if (ride.getStatus() == RideStatus.COMPLETED) {
			throw new RideAlreadyCompletedException("Ride already completed: " + ride.getId());
		}
		if (ride.getStatus() == RideStatus.CANCELLED) {
			throw new RideAlreadyCancelledException("Ride already cancelled: " + ride.getId());
		}
	}

	private RuntimeException conflictFor(Ride ride) {
		if (ride.getStatus() == RideStatus.CANCELLED) {
			return new RideAlreadyCancelledException("Ride already cancelled: " + ride.getId());
		}
		return new RideAlreadyCompletedException("Ride already completed: " + ride.getId());
	}

	private void validateDistance(Double distanceKm) {
		if (distanceKm == null || !Double.isFinite(distanceKm) || distanceKm < 0) {
			throw new InvalidDistanceException("Distance must be a non-negative finite number");
		}
	}

	private Driver claimDriver(List<DriverCandidate> nearby, CarType requestedCarType) {
		List<DriverCandidate> candidates = new ArrayList<>();
		candidates.addAll(rankByType(nearby, requestedCarType));
		if (requestedCarType == CarType.HATCHBACK) {
			candidates.addAll(rankByType(nearby, CarType.SEDAN));
		}

		for (DriverCandidate candidate : candidates) {
			Long driverId = candidate.driver().getId();
			if (driverRepository.claimIfAvailable(driverId) == 1) {
				return driverRepository.findById(driverId)
						.orElseThrow(() -> new NoEligibleDriverException("No eligible driver found"));
			}
		}
		throw new NoEligibleDriverException("No eligible driver found");
	}

	private List<DriverCandidate> findNearby(double pickupLatitude, double pickupLongitude) {
		List<DriverCandidate> nearby = new ArrayList<>();
		for (Driver driver : driverRepository.findByAvailableTrue()) {
			Cab cab = driver.getCab();
			if (cab == null) {
				continue;
			}
			double distanceKm = DistanceCalculator.haversineKm(pickupLatitude, pickupLongitude, cab.getLatitude(),
					cab.getLongitude());
			if (distanceKm <= searchRadiusKm) {
				nearby.add(new DriverCandidate(driver, distanceKm));
			}
		}
		return nearby;
	}

	private List<DriverCandidate> rankByType(List<DriverCandidate> nearby, CarType carType) {
		List<DriverCandidate> matches = new ArrayList<>();
		for (DriverCandidate candidate : nearby) {
			if (candidate.driver().getCab().getCarType() == carType) {
				matches.add(candidate);
			}
		}
		return driverMatchingStrategy.rank(matches);
	}

	private record DiscountedFare(BigDecimal originalFare, BigDecimal discountAmount, BigDecimal finalFare) {
	}

}

package com.example.ridehailing.repository;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.ridehailing.entity.Ride;

public interface RideRepository extends JpaRepository<Ride, Long> {

	List<Ride> findByUser_IdOrderByIdDesc(Long userId);

	List<Ride> findByDriver_IdOrderByIdDesc(Long driverId);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			UPDATE Ride r SET r.status = 'CANCELLED', r.cancellationFee = :fee
			WHERE r.id = :rideId AND r.status = 'ONGOING'
			""")
	int cancelIfOngoing(@Param("rideId") Long rideId, @Param("fee") BigDecimal fee);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			UPDATE Ride r SET r.status = 'COMPLETED', r.distanceKm = :distanceKm, r.finalFare = :finalFare
			WHERE r.id = :rideId AND r.status = 'ONGOING'
			""")
	int completeIfOngoing(@Param("rideId") Long rideId, @Param("distanceKm") double distanceKm,
			@Param("finalFare") BigDecimal finalFare);

}

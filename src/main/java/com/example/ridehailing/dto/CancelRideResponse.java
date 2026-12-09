package com.example.ridehailing.dto;

import java.math.BigDecimal;

import com.example.ridehailing.entity.RideStatus;

public record CancelRideResponse(
		Long rideId,
		RideStatus status,
		BigDecimal cancellationFee
) {
}

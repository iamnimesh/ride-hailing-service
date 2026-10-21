package com.example.ridehailing.cancellation;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

public class TwoMinuteFlatCancellationFeePolicy implements CancellationFeePolicy {

	private static final Duration FREE_WINDOW = Duration.ofMinutes(2);
	private static final BigDecimal LATE_FEE = new BigDecimal("30.00");

	@Override
	public BigDecimal calculateFee(Instant bookedAt, Instant cancelledAt) {
		Duration elapsed = Duration.between(bookedAt, cancelledAt);
		if (elapsed.compareTo(FREE_WINDOW) <= 0) {
			return BigDecimal.ZERO.setScale(2);
		}
		return LATE_FEE;
	}

}

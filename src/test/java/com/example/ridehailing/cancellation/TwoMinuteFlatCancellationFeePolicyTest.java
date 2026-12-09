package com.example.ridehailing.cancellation;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TwoMinuteFlatCancellationFeePolicyTest {

	private final TwoMinuteFlatCancellationFeePolicy policy = new TwoMinuteFlatCancellationFeePolicy();

	@Test
	void noFeeWithinTwoMinutes() {
		Instant bookedAt = Instant.parse("2026-01-01T12:00:00Z");
		Instant cancelledAt = bookedAt.plus(Duration.ofMinutes(2));
		assertEquals(new BigDecimal("0.00"), policy.calculateFee(bookedAt, cancelledAt));
	}

	@Test
	void flatFeeAfterTwoMinutes() {
		Instant bookedAt = Instant.parse("2026-01-01T12:00:00Z");
		Instant cancelledAt = bookedAt.plus(Duration.ofMinutes(2).plusSeconds(1));
		assertEquals(new BigDecimal("30.00"), policy.calculateFee(bookedAt, cancelledAt));
	}

}

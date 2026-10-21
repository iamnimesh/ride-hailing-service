package com.example.ridehailing.cancellation;

import java.math.BigDecimal;
import java.time.Instant;

public interface CancellationFeePolicy {

	BigDecimal calculateFee(Instant bookedAt, Instant cancelledAt);

}

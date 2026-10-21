package com.example.ridehailing.cancellation;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CancellationConfiguration {

	@Bean
	CancellationFeePolicy cancellationFeePolicy() {
		return new TwoMinuteFlatCancellationFeePolicy();
	}

}

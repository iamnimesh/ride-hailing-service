package com.example.ridehailing.matching;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DriverMatchingConfiguration {

	@Bean
	DriverMatchingStrategy driverMatchingStrategy(
			@Value("${ride.matching.strategy:nearest}") String strategy) {
		return switch (strategy) {
			case "nearest" -> new NearestDriverMatchingStrategy();
			case "highest-rated" -> new HighestRatedDriverMatchingStrategy();
			default -> throw new IllegalArgumentException(
					"ride.matching.strategy must be 'nearest' or 'highest-rated', was: " + strategy);
		};
	}

}

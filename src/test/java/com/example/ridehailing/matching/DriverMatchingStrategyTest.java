package com.example.ridehailing.matching;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.ridehailing.entity.Driver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DriverMatchingStrategyTest {

	private final NearestDriverMatchingStrategy nearest = new NearestDriverMatchingStrategy();
	private final HighestRatedDriverMatchingStrategy highestRated = new HighestRatedDriverMatchingStrategy();

	@Test
	void nearestStrategyPrefersTheCloserDriver() {
		DriverCandidate near = candidate(2, 3.0, 1.0);
		DriverCandidate far = candidate(1, 5.0, 3.0);

		assertEquals(List.of(2L, 1L), ids(nearest.rank(List.of(far, near))));
	}

	@Test
	void nearestStrategyPrefersLowerIdWhenDistancesAreEqual() {
		DriverCandidate higherId = candidate(8, 5.0, 1.0);
		DriverCandidate lowerId = candidate(3, 1.0, 1.0);

		assertEquals(List.of(3L, 8L), ids(nearest.rank(List.of(higherId, lowerId))));
	}

	@Test
	void highestRatedStrategyPrefersHigherRatingOverACloserDriver() {
		DriverCandidate nearLow = candidate(1, 3.0, 1.0);
		DriverCandidate farHigh = candidate(2, 4.5, 4.0);

		assertEquals(List.of(2L, 1L), ids(highestRated.rank(List.of(nearLow, farHigh))));
	}

	@Test
	void highestRatedStrategyPrefersNearestDriverWhenRatingsAreEqual() {
		DriverCandidate near = candidate(4, 4.5, 1.0);
		DriverCandidate far = candidate(2, 4.5, 3.0);

		assertEquals(List.of(4L, 2L), ids(highestRated.rank(List.of(far, near))));
	}

	@Test
	void highestRatedStrategyPrefersLowerIdWhenRatingAndDistanceAreEqual() {
		DriverCandidate higherId = candidate(9, 4.0, 2.0);
		DriverCandidate lowerId = candidate(5, 4.0, 2.0);

		assertEquals(List.of(5L, 9L), ids(highestRated.rank(List.of(higherId, lowerId))));
	}

	@Test
	void bothStrategiesReturnEmptyWhenThereAreNoCandidates() {
		assertTrue(nearest.rank(List.of()).isEmpty());
		assertTrue(highestRated.rank(List.of()).isEmpty());
	}

	private static List<Long> ids(List<DriverCandidate> ranked) {
		return ranked.stream().map(candidate -> candidate.driver().getId()).toList();
	}

	private static DriverCandidate candidate(long id, double rating, double distanceKm) {
		Driver driver = new Driver("Driver " + id, "900" + id, rating);
		ReflectionTestUtils.setField(driver, "id", id);
		return new DriverCandidate(driver, distanceKm);
	}

}

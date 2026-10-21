package com.example.ridehailing.matching;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class HighestRatedDriverMatchingStrategy implements DriverMatchingStrategy {

	@Override
	public List<DriverCandidate> rank(List<DriverCandidate> candidates) {
		List<DriverCandidate> ranked = new ArrayList<>(candidates);
		ranked.sort(Comparator
				.comparingDouble((DriverCandidate candidate) -> candidate.driver().getRating())
				.reversed()
				.thenComparingDouble((DriverCandidate candidate) -> candidate.distanceKm())
				.thenComparing(candidate -> candidate.driver().getId()));
		return ranked;
	}

}

package com.example.ridehailing.matching;

import java.util.List;

/**
 * Orders drivers that are already available and inside the search radius.
 * The first driver is the preferred match. Later drivers are tried only when
 * that driver can no longer be reserved.
 */
public interface DriverMatchingStrategy {

	List<DriverCandidate> rank(List<DriverCandidate> candidates);

}

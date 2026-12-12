package com.trego.repository;

import java.time.Instant;
import java.util.List;

/**
 * Read-only view of a user's recorded activity, used to derive progress for the challenge types
 * the backend already has data for (workouts and distance).
 * Production: {@link WorkoutChallengeActivitySource}. Tests supply a lambda.
 */
public interface ChallengeActivitySource {

    /** One completed activity: when it happened and how far it covered (0 when not a distance activity). */
    record Activity(Instant at, double distanceKm) {}

    /** All of the user's completed activities, in no particular order. */
    List<Activity> activities(String uid);
}

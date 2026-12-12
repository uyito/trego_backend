package com.trego.repository;

import com.trego.model.Challenge;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Storage for challenges and self-reported challenge progress.
 * Production: {@link FirestoreChallengeRepository}. Tests: InMemoryChallengeRepository.
 */
public interface ChallengeRepository {

    /** Stores a new challenge, assigning an id if it has none. */
    Challenge create(Challenge challenge);

    /** Empty when there is no such challenge, including for ids Firestore can't address. */
    Optional<Challenge> findById(String id);

    /** Challenges whose participants contain uid. */
    List<Challenge> findByParticipant(String uid);

    /**
     * Up to limit public challenges whose endDate is after {@code endsAfter}, soonest-ending first.
     * May include cancelled ones; callers filter those.
     */
    List<Challenge> findPublic(Instant endsAfter, int limit);

    /**
     * Challenges whose stored status is out of date at {@code now}: {@code upcoming} with
     * startDate &lt;= now, and {@code active} with endDate &lt;= now (up to limit of each). Terminal
     * statuses (completed, cancelled) are never returned.
     */
    List<Challenge> findDueForStatusChange(Instant now, int limit);

    /**
     * Atomically read-modify-write one challenge. The mutator receives the current state and
     * returns the state to store, or null to store nothing. It may run more than once (transaction
     * retries) so it must only change the object it is given, and it may throw a
     * {@code ChallengeException} to abort. Returns the stored (or unchanged) challenge, or empty if
     * the challenge does not exist.
     */
    Optional<Challenge> update(String id, UnaryOperator<Challenge> mutator);

    /** Sets a participant's self-reported progress (absolute value, not an increment). */
    void saveProgress(String challengeId, String uid, double value, Instant at);

    /** Self-reported progress for a challenge, keyed by uid. */
    Map<String, Double> findProgress(String challengeId);

    /** One participant's self-reported progress, if they have reported any. */
    Optional<Double> findProgress(String challengeId, String uid);

    /** Removes a participant's self-reported progress (no-op when there is none). */
    void deleteProgress(String challengeId, String uid);
}

package com.trego.service;

import com.trego.model.Challenge;
import com.trego.repository.ChallengeRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/** In-memory {@link ChallengeRepository} for unit tests. Stores copies so callers can't alias state. */
public class InMemoryChallengeRepository implements ChallengeRepository {

    final Map<String, Challenge> challenges = new LinkedHashMap<>();
    final Map<String, Map<String, Double>> progress = new HashMap<>();
    int updateWrites = 0;

    @Override
    public synchronized Challenge create(Challenge challenge) {
        if (challenge.getId() == null) {
            challenge.setId(UUID.randomUUID().toString());
        }
        challenges.put(challenge.getId(), challenge.copy());
        return challenge.copy();
    }

    @Override
    public synchronized Optional<Challenge> findById(String id) {
        Challenge c = challenges.get(id);
        return c == null ? Optional.empty() : Optional.of(c.copy());
    }

    @Override
    public synchronized List<Challenge> findByParticipant(String uid) {
        List<Challenge> out = new ArrayList<>();
        for (Challenge c : challenges.values()) {
            if (c.getParticipants().contains(uid)) out.add(c.copy());
        }
        return out;
    }

    @Override
    public synchronized List<Challenge> findPublic(int limit) {
        List<Challenge> out = new ArrayList<>();
        for (Challenge c : challenges.values()) {
            if (c.isPublic() && out.size() < limit) out.add(c.copy());
        }
        return out;
    }

    @Override
    public synchronized Optional<Challenge> update(String id, UnaryOperator<Challenge> mutator) {
        Challenge current = challenges.get(id);
        if (current == null) return Optional.empty();
        Challenge next = mutator.apply(current.copy());
        if (next == null) return Optional.of(current.copy());
        challenges.put(id, next.copy());
        updateWrites++;
        return Optional.of(next.copy());
    }

    @Override
    public synchronized void saveProgress(String challengeId, String uid, double value, Instant at) {
        progress.computeIfAbsent(challengeId, k -> new HashMap<>()).put(uid, value);
    }

    @Override
    public synchronized Map<String, Double> findProgress(String challengeId) {
        return new HashMap<>(progress.getOrDefault(challengeId, Map.of()));
    }
}

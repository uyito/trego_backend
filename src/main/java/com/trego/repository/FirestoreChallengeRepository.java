package com.trego.repository;

import com.google.api.core.ApiFuture;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.QuerySnapshot;
import com.trego.model.Challenge;
import com.trego.service.ChallengeException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.function.UnaryOperator;

/**
 * Firestore-backed {@link ChallengeRepository}. Challenges live in {@code challenges/{id}} (read by
 * participants through the app's realtime listener, written only here); self-reported progress
 * lives in {@code challenge_progress/{challengeId}_{uid}}, which clients cannot read or write.
 * Storage failures surface as {@link IllegalStateException}, like {@link FirestoreClubRepository}.
 *
 * <p>{@link #findPublic} and {@link #findDueForStatusChange} need the composite indexes in
 * {@code firestore.indexes.json} at the repo root.
 */
@Repository
public class FirestoreChallengeRepository implements ChallengeRepository {

    static final String COLLECTION = "challenges";
    static final String PROGRESS_COLLECTION = "challenge_progress";

    @Autowired
    private Firestore firestore;

    @Override
    public Challenge create(Challenge challenge) {
        if (challenge.getId() == null) {
            challenge.setId(UUID.randomUUID().toString());
        }
        Instant now = Instant.now();
        if (challenge.getCreatedAt() == null) {
            challenge.setCreatedAt(now);
        }
        challenge.setUpdatedAt(now);
        await(firestore.collection(COLLECTION).document(challenge.getId()).set(toMap(challenge)), "create challenge");
        return challenge;
    }

    @Override
    public Optional<Challenge> findById(String id) {
        DocumentReference ref = ref(id);
        if (ref == null) return Optional.empty();
        DocumentSnapshot snap = await(ref.get(), "read challenge");
        return snap.exists() ? Optional.of(fromSnapshot(snap)) : Optional.empty();
    }

    @Override
    public List<Challenge> findByParticipant(String uid) {
        return all(await(firestore.collection(COLLECTION)
                .whereArrayContains("participants", uid).get(), "find challenges by participant"));
    }

    /** Index: isPublic ASC, endDate ASC. */
    @Override
    public List<Challenge> findPublic(Instant endsAfter, int limit) {
        QuerySnapshot snap = await(firestore.collection(COLLECTION)
                .whereEqualTo("isPublic", true)
                .whereGreaterThan("endDate", ts(endsAfter))
                .orderBy("endDate")
                .limit(limit).get(), "find public challenges");
        return all(snap);
    }

    /** Indexes: status ASC + startDate ASC, and status ASC + endDate ASC. */
    @Override
    public List<Challenge> findDueForStatusChange(Instant now, int limit) {
        List<Challenge> out = all(await(firestore.collection(COLLECTION)
                .whereEqualTo("status", Challenge.STATUS_UPCOMING)
                .whereLessThanOrEqualTo("startDate", ts(now))
                .limit(limit).get(), "find challenges due to start"));
        out.addAll(all(await(firestore.collection(COLLECTION)
                .whereEqualTo("status", Challenge.STATUS_ACTIVE)
                .whereLessThanOrEqualTo("endDate", ts(now))
                .limit(limit).get(), "find challenges due to end")));
        return out;
    }

    private static List<Challenge> all(QuerySnapshot snap) {
        List<Challenge> out = new ArrayList<>();
        for (DocumentSnapshot d : snap.getDocuments()) {
            out.add(fromSnapshot(d));
        }
        return out;
    }

    @Override
    public Optional<Challenge> update(String id, UnaryOperator<Challenge> mutator) {
        DocumentReference ref = ref(id);
        if (ref == null) return Optional.empty();
        try {
            return firestore.runTransaction(tx -> {
                DocumentSnapshot snap = tx.get(ref).get();
                if (!snap.exists()) {
                    return Optional.<Challenge>empty();
                }
                Challenge current = fromSnapshot(snap);
                Challenge next = mutator.apply(current);
                if (next == null) {
                    return Optional.of(current);
                }
                next.setUpdatedAt(Instant.now());
                tx.set(ref, toMap(next));
                return Optional.of(next);
            }).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("update challenge interrupted", e);
        } catch (ExecutionException e) {
            // A ChallengeException thrown by the mutator aborts the transaction; pass it through.
            for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
                if (t instanceof ChallengeException ce) {
                    throw ce;
                }
            }
            throw new IllegalStateException("update challenge failed", e);
        }
    }

    @Override
    public void saveProgress(String challengeId, String uid, double value, Instant at) {
        Map<String, Object> m = new HashMap<>();
        m.put("challengeId", challengeId);
        m.put("uid", uid);
        m.put("value", value);
        m.put("updatedAt", ts(at));
        await(firestore.collection(PROGRESS_COLLECTION).document(progressId(challengeId, uid)).set(m), "save progress");
    }

    @Override
    public Map<String, Double> findProgress(String challengeId) {
        QuerySnapshot snap = await(firestore.collection(PROGRESS_COLLECTION)
                .whereEqualTo("challengeId", challengeId).get(), "read progress");
        Map<String, Double> out = new HashMap<>();
        for (DocumentSnapshot d : snap.getDocuments()) {
            Object v = d.get("value");
            String uid = d.getString("uid");
            if (uid != null && v instanceof Number n) {
                out.put(uid, n.doubleValue());
            }
        }
        return out;
    }

    @Override
    public Optional<Double> findProgress(String challengeId, String uid) {
        DocumentSnapshot d = await(firestore.collection(PROGRESS_COLLECTION)
                .document(progressId(challengeId, uid)).get(), "read progress");
        return d.exists() && d.get("value") instanceof Number n ? Optional.of(n.doubleValue()) : Optional.empty();
    }

    @Override
    public void deleteProgress(String challengeId, String uid) {
        await(firestore.collection(PROGRESS_COLLECTION).document(progressId(challengeId, uid)).delete(),
                "delete progress");
    }

    private static String progressId(String challengeId, String uid) {
        return challengeId + "_" + uid;
    }

    /**
     * The challenge's document, or null when Firestore can't address the id (blank, contains '/',
     * reserved name...): it throws IllegalArgumentException for those, which would otherwise be a 500.
     */
    private DocumentReference ref(String id) {
        if (id == null || id.isBlank()) return null;
        try {
            return firestore.collection(COLLECTION).document(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static <T> T await(ApiFuture<T> future, String what) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(what + " interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(what + " failed", e);
        }
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.ofTimeSecondsAndNanos(i.getEpochSecond(), i.getNano());
    }

    private static Instant instant(Object o) {
        return o instanceof Timestamp t ? Instant.ofEpochSecond(t.getSeconds(), t.getNanos()) : null;
    }

    static Map<String, Object> toMap(Challenge c) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", c.getId());
        m.put("title", c.getTitle());
        m.put("name", c.getTitle()); // read by the app's realtime listener
        m.put("description", c.getDescription());
        m.put("type", c.getType());
        m.put("target", c.getTarget());
        m.put("duration", c.getDurationDays());
        m.put("startDate", ts(c.getStartDate()));
        m.put("endDate", ts(c.getEndDate()));
        m.put("isPublic", c.isPublic());
        m.put("maxParticipants", c.getMaxParticipants());
        m.put("creatorId", c.getCreatorId());
        m.put("creatorName", c.getCreatorName());
        m.put("participants", new ArrayList<>(c.getParticipants()));
        Map<String, Object> members = new HashMap<>();
        c.getMembers().forEach((uid, mem) -> {
            Map<String, Object> mm = new HashMap<>();
            mm.put("name", mem.getName());
            mm.put("joinedAt", ts(mem.getJoinedAt()));
            members.put(uid, mm);
        });
        m.put("members", members);
        m.put("status", c.getStatus());
        m.put("lastUpdate", c.getLastUpdate());
        m.put("inviteCode", c.getInviteCode());
        m.put("createdAt", ts(c.getCreatedAt()));
        m.put("updatedAt", ts(c.getUpdatedAt()));
        return m;
    }

    @SuppressWarnings("unchecked")
    static Challenge fromSnapshot(DocumentSnapshot d) {
        Challenge c = new Challenge();
        c.setId(d.getId());
        c.setTitle(d.getString("title"));
        c.setDescription(d.getString("description"));
        c.setType(d.getString("type"));
        Object target = d.get("target");
        c.setTarget(target instanceof Number n ? n.intValue() : 0);
        Object duration = d.get("duration");
        c.setDurationDays(duration instanceof Number n ? n.intValue() : 0);
        c.setStartDate(instant(d.get("startDate")));
        c.setEndDate(instant(d.get("endDate")));
        c.setPublic(Boolean.TRUE.equals(d.getBoolean("isPublic")));
        Object max = d.get("maxParticipants");
        c.setMaxParticipants(max instanceof Number n ? n.intValue() : null);
        c.setCreatorId(d.getString("creatorId"));
        c.setCreatorName(d.getString("creatorName"));
        Object participants = d.get("participants");
        c.setParticipants(participants instanceof List
                ? new ArrayList<>((List<String>) participants) : new ArrayList<>());
        Map<String, Challenge.Member> members = new LinkedHashMap<>();
        Object rawMembers = d.get("members");
        if (rawMembers instanceof Map) {
            ((Map<String, Object>) rawMembers).forEach((uid, v) -> {
                if (v instanceof Map) {
                    Map<String, Object> mm = (Map<String, Object>) v;
                    members.put(uid, new Challenge.Member((String) mm.get("name"), instant(mm.get("joinedAt"))));
                }
            });
        }
        c.setMembers(members);
        c.setStatus(d.getString("status"));
        c.setLastUpdate(d.getString("lastUpdate"));
        c.setInviteCode(d.getString("inviteCode"));
        c.setCreatedAt(instant(d.get("createdAt")));
        c.setUpdatedAt(instant(d.get("updatedAt")));
        return c;
    }
}

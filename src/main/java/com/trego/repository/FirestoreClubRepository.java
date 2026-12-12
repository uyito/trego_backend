package com.trego.repository;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.FieldValue;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.QuerySnapshot;
import com.trego.model.Club;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@Repository
public class FirestoreClubRepository implements ClubRepository {

    static final String COLLECTION = "clubs";

    @Autowired
    private Firestore firestore;

    @Override
    public Club create(Club club) {
        if (club.getId() == null) {
            club.setId(UUID.randomUUID().toString());
        }
        if (club.getCreatedAt() == null) {
            club.setCreatedAt(Instant.now());
        }
        await(firestore.collection(COLLECTION).document(club.getId()).set(toMap(club)), "create club");
        return club;
    }

    @Override
    public Optional<Club> findById(String clubId) {
        DocumentSnapshot snap = await(firestore.collection(COLLECTION).document(clubId).get(), "read club");
        return snap.exists() ? Optional.of(fromSnapshot(snap)) : Optional.empty();
    }

    @Override
    public Optional<Club> findByJoinCode(String joinCode) {
        QuerySnapshot snap = await(firestore.collection(COLLECTION)
                .whereEqualTo("joinCode", joinCode).limit(1).get(), "find club by code");
        return snap.isEmpty() ? Optional.empty() : Optional.of(fromSnapshot(snap.getDocuments().get(0)));
    }

    @Override
    public List<Club> findByMember(String uid) {
        QuerySnapshot snap = await(firestore.collection(COLLECTION)
                .whereArrayContains("memberIds", uid).get(), "find clubs by member");
        List<Club> out = new ArrayList<>();
        for (DocumentSnapshot d : snap.getDocuments()) {
            out.add(fromSnapshot(d));
        }
        return out;
    }

    @Override
    public boolean addMember(String clubId, String uid, int maxMembers) {
        DocumentReference ref = firestore.collection(COLLECTION).document(clubId);
        return await(firestore.runTransaction(tx -> {
            DocumentSnapshot snap = tx.get(ref).get();
            if (!snap.exists()) {
                return false;
            }
            List<String> members = fromSnapshot(snap).getMemberIds();
            if (members.contains(uid)) {
                return true;
            }
            if (members.size() >= maxMembers) {
                return false;
            }
            tx.update(ref, "memberIds", FieldValue.arrayUnion(uid));
            return true;
        }), "add club member");
    }

    @Override
    public void setJoinCode(String clubId, String joinCode) {
        await(firestore.collection(COLLECTION).document(clubId).update("joinCode", joinCode), "set join code");
    }

    @Override
    public void removeMember(String clubId, String uid) {
        await(firestore.collection(COLLECTION).document(clubId)
                .update("memberIds", FieldValue.arrayRemove(uid)), "remove club member");
    }

    @Override
    public void delete(String clubId) {
        await(firestore.collection(COLLECTION).document(clubId).delete(), "delete club");
    }

    private static <T> T await(com.google.api.core.ApiFuture<T> future, String what) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(what + " interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(what + " failed", e);
        }
    }

    static Map<String, Object> toMap(Club c) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", c.getId());
        m.put("name", c.getName());
        m.put("ownerId", c.getOwnerId());
        m.put("memberIds", c.getMemberIds());
        m.put("joinCode", c.getJoinCode());
        Instant created = c.getCreatedAt();
        m.put("createdAt", created == null ? null
                : Timestamp.ofTimeSecondsAndNanos(created.getEpochSecond(), created.getNano()));
        return m;
    }

    @SuppressWarnings("unchecked")
    static Club fromSnapshot(DocumentSnapshot d) {
        Club c = new Club();
        c.setId(d.getId());
        c.setName(d.getString("name"));
        c.setOwnerId(d.getString("ownerId"));
        Object members = d.get("memberIds");
        c.setMemberIds(members instanceof List ? new ArrayList<>((List<String>) members) : new ArrayList<>());
        c.setJoinCode(d.getString("joinCode"));
        Timestamp t = d.getTimestamp("createdAt");
        c.setCreatedAt(t == null ? null : Instant.ofEpochSecond(t.getSeconds(), t.getNanos()));
        return c;
    }
}

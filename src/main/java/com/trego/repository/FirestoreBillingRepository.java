package com.trego.repository;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.SetOptions;
import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Plan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.function.UnaryOperator;

@Repository
public class FirestoreBillingRepository implements BillingRepository {

    static final String COLLECTION = "billing";

    @Autowired
    private Firestore firestore;

    @Override
    public Optional<BillingRecord> find(BillingOwnerType ownerType, String ownerId) {
        try {
            DocumentSnapshot snap = doc(ownerType, ownerId).get().get();
            return snap.exists() ? Optional.of(fromSnapshot(snap)) : Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("billing read interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("billing read failed for " + ownerType + "/" + ownerId, e);
        }
    }

    @Override
    public BillingRecord update(BillingOwnerType ownerType, String ownerId, UnaryOperator<BillingRecord> change) {
        DocumentReference ref = doc(ownerType, ownerId);
        try {
            return firestore.runTransaction(tx -> {
                DocumentSnapshot snap = tx.get(ref).get();
                BillingRecord current = snap.exists()
                        ? fromSnapshot(snap)
                        : new BillingRecord(ownerType, ownerId);
                BillingRecord next = change.apply(current.copy());
                if (next == null) {
                    return current;
                }
                next.setOwnerType(ownerType);
                next.setOwnerId(ownerId);
                next.setUpdatedAt(Instant.now());
                tx.set(ref, toMap(next));
                return next;
            }).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("billing update interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("billing update failed for " + ownerType + "/" + ownerId, e);
        }
    }

    @Override
    public void mirrorUserSubscription(String uid, String subscriptionStatus, String subscriptionId) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("subscriptionStatus", subscriptionStatus);
        fields.put("subscriptionId", subscriptionId);
        try {
            firestore.collection("users").document(uid).set(fields, SetOptions.merge()).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("user mirror interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("user mirror failed for " + uid, e);
        }
    }

    @Override
    public void delete(BillingOwnerType ownerType, String ownerId) {
        try {
            doc(ownerType, ownerId).delete().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("billing delete interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("billing delete failed for " + ownerType + "/" + ownerId, e);
        }
    }

    private DocumentReference doc(BillingOwnerType ownerType, String ownerId) {
        return firestore.collection(COLLECTION).document(BillingRecord.documentId(ownerType, ownerId));
    }

    static Map<String, Object> toMap(BillingRecord r) {
        Map<String, Object> m = new HashMap<>();
        m.put("ownerType", r.getOwnerType().name());
        m.put("ownerId", r.getOwnerId());
        m.put("plan", r.getPlan() == null ? null : r.getPlan().name());
        m.put("status", r.getStatus());
        m.put("stripeCustomerId", r.getStripeCustomerId());
        m.put("stripeSubscriptionId", r.getStripeSubscriptionId());
        m.put("currentPeriodEnd", toTimestamp(r.getCurrentPeriodEnd()));
        m.put("cancelAtPeriodEnd", r.isCancelAtPeriodEnd());
        m.put("lastEventCreated", r.getLastEventCreated());
        m.put("pendingCheckoutSessionId", r.getPendingCheckoutSessionId());
        m.put("updatedAt", toTimestamp(r.getUpdatedAt()));
        return m;
    }

    static BillingRecord fromSnapshot(DocumentSnapshot d) {
        BillingRecord r = new BillingRecord();
        r.setOwnerType(BillingOwnerType.valueOf(d.getString("ownerType")));
        r.setOwnerId(d.getString("ownerId"));
        r.setPlan(Plan.fromString(d.getString("plan")));
        String status = d.getString("status");
        r.setStatus(status == null ? BillingRecord.STATUS_NONE : status);
        r.setStripeCustomerId(d.getString("stripeCustomerId"));
        r.setStripeSubscriptionId(d.getString("stripeSubscriptionId"));
        r.setCurrentPeriodEnd(toInstant(d.getTimestamp("currentPeriodEnd")));
        r.setCancelAtPeriodEnd(Boolean.TRUE.equals(d.getBoolean("cancelAtPeriodEnd")));
        Long last = d.getLong("lastEventCreated");
        r.setLastEventCreated(last == null ? 0L : last);
        r.setPendingCheckoutSessionId(d.getString("pendingCheckoutSessionId"));
        r.setUpdatedAt(toInstant(d.getTimestamp("updatedAt")));
        return r;
    }

    private static Timestamp toTimestamp(Instant i) {
        return i == null ? null : Timestamp.ofTimeSecondsAndNanos(i.getEpochSecond(), i.getNano());
    }

    private static Instant toInstant(Timestamp t) {
        return t == null ? null : Instant.ofEpochSecond(t.getSeconds(), t.getNanos());
    }
}

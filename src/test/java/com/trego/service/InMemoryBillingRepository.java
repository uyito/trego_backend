package com.trego.service;

import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.repository.BillingRepository;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

public class InMemoryBillingRepository implements BillingRepository {
    public final Map<String, BillingRecord> records = new HashMap<>();
    /** uid -> {subscriptionStatus, subscriptionId} as last mirrored onto the user doc. */
    public final Map<String, String[]> userMirror = new HashMap<>();

    @Override
    public synchronized Optional<BillingRecord> find(BillingOwnerType ownerType, String ownerId) {
        BillingRecord r = records.get(BillingRecord.documentId(ownerType, ownerId));
        return Optional.ofNullable(r == null ? null : r.copy());
    }

    @Override
    public synchronized BillingRecord update(BillingOwnerType ownerType, String ownerId, UnaryOperator<BillingRecord> change) {
        String key = BillingRecord.documentId(ownerType, ownerId);
        BillingRecord current = records.containsKey(key) ? records.get(key) : new BillingRecord(ownerType, ownerId);
        BillingRecord next = change.apply(current.copy());
        if (next == null) {
            return current.copy();
        }
        next.setOwnerType(ownerType);
        next.setOwnerId(ownerId);
        next.setUpdatedAt(Instant.now());
        records.put(key, next.copy());
        return next;
    }

    @Override
    public synchronized void mirrorUserSubscription(String uid, String subscriptionStatus, String subscriptionId) {
        userMirror.put(uid, new String[]{subscriptionStatus, subscriptionId});
    }

    @Override
    public synchronized void delete(BillingOwnerType ownerType, String ownerId) {
        records.remove(BillingRecord.documentId(ownerType, ownerId));
    }

    public void put(BillingRecord r) {
        records.put(r.documentId(), r.copy());
    }
}

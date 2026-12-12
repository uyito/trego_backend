package com.trego.repository;

import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;

import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Storage for billing records. Production: FirestoreBillingRepository.
 * Tests: InMemoryBillingRepository.
 */
public interface BillingRepository {

    Optional<BillingRecord> find(BillingOwnerType ownerType, String ownerId);

    /**
     * Atomically read-modify-write one owner's record. The function receives the current
     * record (or a fresh one with status "none" if none exists) and returns the record to
     * store, or null to leave storage unchanged. Returns what is stored afterwards.
     */
    BillingRecord update(BillingOwnerType ownerType, String ownerId, UnaryOperator<BillingRecord> change);

    /**
     * Mirror an individual subscription onto users/{uid} (subscriptionStatus, subscriptionId)
     * so existing readers of the user document see the same state. Writes only those two fields.
     */
    void mirrorUserSubscription(String uid, String subscriptionStatus, String subscriptionId);

    /** Delete one owner's record; no-op if absent. */
    void delete(BillingOwnerType ownerType, String ownerId);
}

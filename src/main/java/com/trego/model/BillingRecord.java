package com.trego.model;

import java.time.Instant;
import java.util.Set;

/**
 * Billing state for one owner (a user or a club), mirrored from Stripe by the webhook.
 * Stored in Firestore at billing/{OWNERTYPE}_{ownerId}.
 */
public class BillingRecord {

    /** Stripe subscription statuses that grant access. past_due keeps access while Stripe retries the card. */
    public static final Set<String> ENTITLED_STATUSES = Set.of("active", "trialing", "past_due");

    public static final String STATUS_NONE = "none";

    private BillingOwnerType ownerType;
    private String ownerId;
    private Plan plan;
    private String status = STATUS_NONE;
    private String stripeCustomerId;
    private String stripeSubscriptionId;
    private Instant currentPeriodEnd;
    private boolean cancelAtPeriodEnd;
    /** Stripe event.created (epoch seconds) of the last subscription event applied; guards against out-of-order delivery. */
    private long lastEventCreated;
    /** The Checkout session started most recently and not yet completed; any older open one is expired. */
    private String pendingCheckoutSessionId;
    private Instant updatedAt;

    public BillingRecord() {
    }

    public BillingRecord(BillingOwnerType ownerType, String ownerId) {
        this.ownerType = ownerType;
        this.ownerId = ownerId;
    }

    public static String documentId(BillingOwnerType ownerType, String ownerId) {
        return ownerType.name() + "_" + ownerId;
    }

    public String documentId() {
        return documentId(ownerType, ownerId);
    }

    public boolean isEntitled() {
        return status != null && ENTITLED_STATUSES.contains(status);
    }

    public BillingRecord copy() {
        BillingRecord c = new BillingRecord(ownerType, ownerId);
        c.plan = plan;
        c.status = status;
        c.stripeCustomerId = stripeCustomerId;
        c.stripeSubscriptionId = stripeSubscriptionId;
        c.currentPeriodEnd = currentPeriodEnd;
        c.cancelAtPeriodEnd = cancelAtPeriodEnd;
        c.lastEventCreated = lastEventCreated;
        c.pendingCheckoutSessionId = pendingCheckoutSessionId;
        c.updatedAt = updatedAt;
        return c;
    }

    public BillingOwnerType getOwnerType() { return ownerType; }
    public void setOwnerType(BillingOwnerType ownerType) { this.ownerType = ownerType; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public Plan getPlan() { return plan; }
    public void setPlan(Plan plan) { this.plan = plan; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getStripeCustomerId() { return stripeCustomerId; }
    public void setStripeCustomerId(String stripeCustomerId) { this.stripeCustomerId = stripeCustomerId; }
    public String getStripeSubscriptionId() { return stripeSubscriptionId; }
    public void setStripeSubscriptionId(String stripeSubscriptionId) { this.stripeSubscriptionId = stripeSubscriptionId; }
    public Instant getCurrentPeriodEnd() { return currentPeriodEnd; }
    public void setCurrentPeriodEnd(Instant currentPeriodEnd) { this.currentPeriodEnd = currentPeriodEnd; }
    public boolean isCancelAtPeriodEnd() { return cancelAtPeriodEnd; }
    public void setCancelAtPeriodEnd(boolean cancelAtPeriodEnd) { this.cancelAtPeriodEnd = cancelAtPeriodEnd; }
    public long getLastEventCreated() { return lastEventCreated; }
    public void setLastEventCreated(long lastEventCreated) { this.lastEventCreated = lastEventCreated; }
    public String getPendingCheckoutSessionId() { return pendingCheckoutSessionId; }
    public void setPendingCheckoutSessionId(String pendingCheckoutSessionId) { this.pendingCheckoutSessionId = pendingCheckoutSessionId; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

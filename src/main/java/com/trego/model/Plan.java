package com.trego.model;

/**
 * The paid plans Trego sells. Prices are display values only; the amount Stripe
 * charges comes from the Stripe Price whose ID is configured for each plan.
 */
public enum Plan {
    INDIVIDUAL_PREMIUM("Trego Premium", 799, "usd", "month", BillingOwnerType.USER),
    CLUB("Trego Club", 9900, "usd", "month", BillingOwnerType.CLUB);

    private final String displayName;
    private final long unitAmountCents;
    private final String currency;
    private final String interval;
    private final BillingOwnerType ownerType;

    Plan(String displayName, long unitAmountCents, String currency, String interval, BillingOwnerType ownerType) {
        this.displayName = displayName;
        this.unitAmountCents = unitAmountCents;
        this.currency = currency;
        this.interval = interval;
        this.ownerType = ownerType;
    }

    public String getDisplayName() { return displayName; }
    public long getUnitAmountCents() { return unitAmountCents; }
    public String getCurrency() { return currency; }
    public String getInterval() { return interval; }
    public BillingOwnerType getOwnerType() { return ownerType; }

    /** Parses a plan name case-insensitively; returns null for unknown or blank input. */
    public static Plan fromString(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (Plan p : values()) {
            if (p.name().equalsIgnoreCase(value.trim())) {
                return p;
            }
        }
        return null;
    }
}

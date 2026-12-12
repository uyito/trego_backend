package com.trego.dto.billing;

import java.time.Instant;

/** One subscription's state as last reported by Stripe. */
public record SubscriptionInfoDto(String plan, String status, boolean active,
                                  Instant currentPeriodEnd, boolean cancelAtPeriodEnd) {
}

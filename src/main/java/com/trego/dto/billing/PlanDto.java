package com.trego.dto.billing;

/** A plan as shown on the app's plan screen. available is false until its Stripe price is configured. */
public record PlanDto(String plan, String name, long unitAmountCents, String currency,
                      String interval, String ownerType, boolean available) {
}

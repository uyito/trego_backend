package com.trego.dto.billing;

import java.util.List;

/**
 * Response of GET /billing/subscription.
 * premiumSource is INDIVIDUAL, CLUB, TRIAL or ADMIN, or null when premium is false.
 * individual is null if the user never started an Individual subscription.
 */
public record SubscriptionStatusDto(boolean premium, String premiumSource,
                                    SubscriptionInfoDto individual, List<ClubSubscriptionDto> clubs) {
}

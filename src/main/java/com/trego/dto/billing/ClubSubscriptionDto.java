package com.trego.dto.billing;

/** A club the user belongs to, with the club's subscription (null if it never subscribed). */
public record ClubSubscriptionDto(String clubId, String name, String role, SubscriptionInfoDto subscription) {
}

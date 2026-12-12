package com.trego.dto.billing;

import java.time.Instant;
import java.util.List;

/** A club as returned by /clubs. joinCode and memberIds are only included for the owner. */
public record ClubDto(String id, String name, String ownerId, String role, int memberCount,
                      List<String> memberIds, String joinCode, boolean subscriptionActive,
                      Instant createdAt) {
}

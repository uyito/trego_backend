package com.trego.repository;

import com.google.cloud.Timestamp;
import com.trego.model.Challenge;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The app's realtime listener reads challenges/{id} directly, so the stored field names matter. */
class FirestoreChallengeRepositoryMappingTest {

    @Test
    void storesTheFieldsTheAppListenerReads() {
        Challenge c = new Challenge();
        c.setId("c1");
        c.setTitle("Ten workouts");
        c.setType("workouts");
        c.setTarget(10);
        c.setDurationDays(30);
        c.setStartDate(Instant.parse("2026-12-01T00:00:00Z"));
        c.setEndDate(Instant.parse("2026-12-31T00:00:00Z"));
        c.setPublic(true);
        c.addParticipant("alice", "Alice", Instant.parse("2026-12-01T00:00:00Z"));
        c.setStatus(Challenge.STATUS_ACTIVE);
        c.setLastUpdate("Alice joined");

        Map<String, Object> m = FirestoreChallengeRepository.toMap(c);

        assertThat(m.get("name")).isEqualTo("Ten workouts");
        assertThat(m.get("title")).isEqualTo("Ten workouts");
        assertThat(m.get("participants")).isEqualTo(List.of("alice"));
        assertThat(m.get("status")).isEqualTo("active");
        assertThat(m.get("lastUpdate")).isInstanceOf(String.class).isEqualTo("Alice joined");
        assertThat(m.get("isPublic")).isEqualTo(true);
        assertThat(m.get("duration")).isEqualTo(30);
        assertThat(m.get("startDate")).isInstanceOf(Timestamp.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> alice = (Map<String, Object>) ((Map<String, Object>) m.get("members")).get("alice");
        assertThat(alice.get("name")).isEqualTo("Alice");
        assertThat(alice.get("joinedAt")).isInstanceOf(Timestamp.class);
    }
}

package com.trego.repository;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.trego.model.Challenge;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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

    @Test
    void readsBackWhatItStores() {
        Challenge c = new Challenge();
        c.setId("c1");
        c.setTitle("Steps week");
        c.setDescription("Walk it");
        c.setType("steps");
        c.setTarget(50000);
        c.setDurationDays(7);
        c.setStartDate(Instant.parse("2026-12-01T00:00:00.123456789Z"));
        c.setEndDate(Instant.parse("2026-12-08T00:00:00Z"));
        c.setPublic(false);
        c.setMaxParticipants(20);
        c.setCreatorId("alice");
        c.setCreatorName("Alice");
        c.addParticipant("alice", "Alice", Instant.parse("2026-12-01T00:00:00Z"));
        c.addParticipant("bob", "Bob", Instant.parse("2026-12-02T00:00:00Z"));
        c.setStatus(Challenge.STATUS_ACTIVE);
        c.setLastUpdate("Bob joined");
        c.setInviteCode("K7QX2MPA");
        c.setCreatedAt(Instant.parse("2026-12-01T00:00:00Z"));
        c.setUpdatedAt(Instant.parse("2026-12-02T00:00:00Z"));

        Challenge back = FirestoreChallengeRepository.fromSnapshot(snapshotOf("c1", FirestoreChallengeRepository.toMap(c)));

        assertThat(back).usingRecursiveComparison().isEqualTo(c);
    }

    @Test
    void readsOldOrPartialDocumentsWithoutFailing() {
        Challenge back = FirestoreChallengeRepository.fromSnapshot(snapshotOf("c2", Map.of("title", "Bare")));

        assertThat(back.getId()).isEqualTo("c2");
        assertThat(back.isPublic()).isFalse();
        assertThat(back.getMaxParticipants()).isNull();
        assertThat(back.getParticipants()).isEmpty();
        assertThat(back.getMembers()).isEmpty();
    }

    @Test
    void idsFirestoreRejectsReadAsMissing() {
        Firestore firestore = mock(Firestore.class);
        CollectionReference challenges = mock(CollectionReference.class);
        when(firestore.collection(FirestoreChallengeRepository.COLLECTION)).thenReturn(challenges);
        when(challenges.document(anyString())).thenThrow(new IllegalArgumentException("Invalid path"));
        FirestoreChallengeRepository repo = new FirestoreChallengeRepository();
        ReflectionTestUtils.setField(repo, "firestore", firestore);

        assertThat(repo.findById("__reserved__")).isEmpty();
        assertThat(repo.findById("")).isEmpty();
        assertThat(repo.update("a/b/c", cur -> cur)).isEmpty();
    }

    /** A snapshot that answers like Firestore would for a document holding these fields. */
    private static DocumentSnapshot snapshotOf(String id, Map<String, Object> fields) {
        DocumentSnapshot d = mock(DocumentSnapshot.class);
        when(d.getId()).thenReturn(id);
        when(d.exists()).thenReturn(true);
        when(d.get(anyString())).thenAnswer(inv -> fields.get(inv.<String>getArgument(0)));
        when(d.getString(anyString())).thenAnswer(inv -> (String) fields.get(inv.<String>getArgument(0)));
        when(d.getBoolean(anyString())).thenAnswer(inv -> (Boolean) fields.get(inv.<String>getArgument(0)));
        return d;
    }
}

package com.trego.service;

import com.trego.model.Challenge;
import com.trego.repository.ChallengeActivitySource.Activity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChallengeServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-01T12:00:00Z");

    private InMemoryChallengeRepository repo;
    private MutableClock clock;
    private Map<String, List<Activity>> activities;
    /** Every activity read: uid, from, to. Synchronized because leaderboards read in parallel. */
    private List<List<Object>> activityReads;
    private ChallengeService service;

    @BeforeEach
    void setUp() {
        repo = new InMemoryChallengeRepository();
        clock = new MutableClock(T0);
        activities = new HashMap<>();
        activityReads = Collections.synchronizedList(new ArrayList<>());
        // Returns everything, ignoring the window, so the service's own window filter is tested too.
        service = new ChallengeService(repo, (uid, from, to) -> {
            activityReads.add(List.of(uid, from, to));
            return activities.getOrDefault(uid, List.of());
        }, clock);
    }

    // --- create ---

    @Test
    void createStoresChallengeAndJoinsCreator() {
        Map<String, Object> view = service.create("alice", "Alice", body("workouts", 10, 30, true));

        assertThat(view.get("title")).isEqualTo("Ten workouts");
        assertThat(view.get("type")).isEqualTo("workouts");
        assertThat(view.get("unit")).isEqualTo("workouts");
        assertThat(view.get("target")).isEqualTo(10);
        assertThat(view.get("duration")).isEqualTo(30);
        assertThat(view.get("status")).isEqualTo("active");
        assertThat(view.get("isPublic")).isEqualTo(true);
        assertThat(view.get("isCreator")).isEqualTo(true);
        assertThat(view.get("isParticipating")).isEqualTo(true);
        assertThat(view.get("participantsCount")).isEqualTo(1);
        assertThat(view.get("userProgress")).isEqualTo(0.0);
        assertThat(view.get("startDate")).isEqualTo(T0.toString());
        assertThat(view.get("endDate")).isEqualTo(T0.plus(Duration.ofDays(30)).toString());
        assertThat(view).doesNotContainKey("inviteCode");

        Challenge stored = repo.challenges.get((String) view.get("id"));
        assertThat(stored.getParticipants()).containsExactly("alice");
        assertThat(stored.getStatus()).isEqualTo("active");
        assertThat(stored.getLastUpdate()).isNotBlank();
        assertThat(stored.getInviteCode()).isNull();
    }

    @Test
    void privateChallengeGetsInviteCodeShownToParticipants() {
        Map<String, Object> view = service.create("alice", "Alice", body("steps", 50000, 7, false));
        assertThat((String) view.get("inviteCode")).hasSize(8);
        assertThat(view.get("progressSource")).isEqualTo("self_reported");
    }

    @Test
    void createDefaultsToPublicAndAcceptsNumericStrings() {
        Map<String, Object> req = new HashMap<>();
        req.put("title", "  Run it  ");
        req.put("type", "Distance");
        req.put("target", "42");
        req.put("duration", 14.0);
        req.put("maxParticipants", null); // the app sends an explicit null
        Map<String, Object> view = service.create("alice", "Alice", req);
        assertThat(view.get("title")).isEqualTo("Run it");
        assertThat(view.get("type")).isEqualTo("distance");
        assertThat(view.get("target")).isEqualTo(42);
        assertThat(view.get("isPublic")).isEqualTo(true);
        assertThat(view.get("maxParticipants")).isNull();
    }

    @Test
    void futureStartDateMakesChallengeUpcoming() {
        Map<String, Object> req = body("workouts", 5, 7, true);
        req.put("startDate", "2026-12-10");
        Map<String, Object> view = service.create("alice", "Alice", req);
        assertThat(view.get("status")).isEqualTo("upcoming");
        assertThat(view.get("startDate")).isEqualTo("2026-12-10T00:00:00Z");
        assertThat(view.get("endDate")).isEqualTo("2026-12-17T00:00:00Z");
    }

    static Stream<Arguments> invalidCreates() {
        return Stream.of(
                Arguments.of("title", null, "INVALID_TITLE"),
                Arguments.of("title", "ab", "INVALID_TITLE"),
                Arguments.of("title", "x".repeat(81), "INVALID_TITLE"),
                Arguments.of("description", "x".repeat(501), "INVALID_DESCRIPTION"),
                Arguments.of("type", "swimming", "INVALID_TYPE"),
                Arguments.of("type", null, "INVALID_TYPE"),
                Arguments.of("target", 0, "INVALID_TARGET"),
                Arguments.of("target", -5, "INVALID_TARGET"),
                Arguments.of("target", 2.5, "INVALID_TARGET"),
                Arguments.of("target", "ten", "INVALID_TARGET"),
                Arguments.of("target", null, "INVALID_TARGET"),
                Arguments.of("target", 10_000_001, "INVALID_TARGET"),
                Arguments.of("duration", 0, "INVALID_DURATION"),
                Arguments.of("duration", 366, "INVALID_DURATION"),
                Arguments.of("duration", null, "INVALID_DURATION"),
                Arguments.of("startDate", "next week", "INVALID_START_DATE"),
                Arguments.of("startDate", "2026-11-20", "INVALID_START_DATE"),
                Arguments.of("startDate", "2027-06-01", "INVALID_START_DATE"),
                Arguments.of("isPublic", "maybe", "INVALID_VISIBILITY"),
                Arguments.of("maxParticipants", 1, "INVALID_MAX_PARTICIPANTS"),
                Arguments.of("maxParticipants", 101, "INVALID_MAX_PARTICIPANTS"));
    }

    @ParameterizedTest
    @MethodSource("invalidCreates")
    void createRejectsInvalidInput(String field, Object value, String code) {
        Map<String, Object> req = body("workouts", 10, 30, true);
        req.put(field, value);
        assertThatThrownBy(() -> service.create("alice", "Alice", req))
                .isInstanceOfSatisfying(ChallengeException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getCode()).isEqualTo(code);
                });
        assertThat(repo.challenges).isEmpty();
    }

    // --- join ---

    @Test
    void joinIsIdempotent() {
        String id = createPublic("alice");
        Map<String, Object> first = service.join("bob", "Bob", id, null);
        int writes = repo.updateWrites;
        Map<String, Object> second = service.join("bob", "Bob", id, null);

        assertThat(first.get("isParticipating")).isEqualTo(true);
        assertThat(second.get("participantsCount")).isEqualTo(2);
        assertThat(repo.updateWrites).isEqualTo(writes);
        assertThat(repo.challenges.get(id).getParticipants()).containsExactly("alice", "bob");
        assertThat(repo.challenges.get(id).getLastUpdate()).isEqualTo("Bob joined");
    }

    @Test
    void privateChallengeNeedsInviteCode() {
        Map<String, Object> created = service.create("alice", "Alice", body("workouts", 5, 7, false));
        String id = (String) created.get("id");
        String code = (String) created.get("inviteCode");

        assertError(() -> service.join("bob", "Bob", id, null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertError(() -> service.join("bob", "Bob", id, "WRONGCOD"), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");

        Map<String, Object> joined = service.join("bob", "Bob", id, code.toLowerCase());
        assertThat(joined.get("isParticipating")).isEqualTo(true);
        assertThat(joined.get("inviteCode")).isEqualTo(code);
    }

    @Test
    void cannotJoinAfterEndDate() {
        String id = createPublic("alice");
        clock.advance(Duration.ofDays(30));
        assertError(() -> service.join("bob", "Bob", id, null), HttpStatus.CONFLICT, "CHALLENGE_ENDED");
        // An existing participant "joining" again is still a harmless no-op.
        assertThat(service.join("alice", "Alice", id, null).get("status")).isEqualTo("completed");
    }

    @Test
    void canJoinUpcomingChallenge() {
        Map<String, Object> req = body("workouts", 5, 7, true);
        req.put("startDate", "2026-12-10");
        String id = (String) service.create("alice", "Alice", req).get("id");
        assertThat(service.join("bob", "Bob", id, null).get("status")).isEqualTo("upcoming");
    }

    @Test
    void cannotJoinFullChallenge() {
        Map<String, Object> req = body("workouts", 5, 7, true);
        req.put("maxParticipants", 2);
        String id = (String) service.create("alice", "Alice", req).get("id");
        service.join("bob", "Bob", id, null);
        assertError(() -> service.join("carol", "Carol", id, null), HttpStatus.CONFLICT, "CHALLENGE_FULL");
    }

    @Test
    void joinUnknownChallengeIs404() {
        assertError(() -> service.join("bob", "Bob", "nope", null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
    }

    // --- leave ---

    @Test
    void leaveIsIdempotent() {
        String id = createPublic("alice");
        service.join("bob", "Bob", id, null);

        assertThat(service.leave("bob", id)).isTrue();
        assertThat(service.leave("bob", id)).isFalse();
        assertThat(service.leave("carol", id)).isFalse();
        assertThat(repo.challenges.get(id).getParticipants()).containsExactly("alice");
        assertThat(repo.challenges.get(id).getLastUpdate()).isEqualTo("Bob left");
    }

    @Test
    void leavingPrivateChallengeYouAreNotInIs404() {
        String id = (String) service.create("alice", "Alice", body("workouts", 5, 7, false)).get("id");
        assertError(() -> service.leave("bob", id), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
    }

    @Test
    void cannotLeaveEndedChallenge() {
        String id = createPublic("alice");
        service.join("bob", "Bob", id, null);
        clock.advance(Duration.ofDays(31));
        assertError(() -> service.leave("bob", id), HttpStatus.CONFLICT, "CHALLENGE_ENDED");
        assertThat(service.leave("carol", id)).isFalse();
    }

    @Test
    void creatorLeavingHandsChallengeToEarliestRemainingParticipant() {
        String id = createPublic("alice");
        clock.advance(Duration.ofHours(1));
        service.join("bob", "Bob", id, null);
        clock.advance(Duration.ofHours(1));
        service.join("carol", "Carol", id, null);

        assertThat(service.leave("alice", id)).isTrue();

        Challenge stored = repo.challenges.get(id);
        assertThat(stored.getCreatorId()).isEqualTo("bob");
        assertThat(stored.getCreatorName()).isEqualTo("Bob");
        assertThat(stored.getParticipants()).containsExactly("bob", "carol");
        assertThat(service.get("bob", id, null).get("isCreator")).isEqualTo(true);
    }

    @Test
    void lastParticipantLeavingCancelsChallenge() {
        String id = createPublic("alice");
        assertThat(service.leave("alice", id)).isTrue();

        assertThat(repo.challenges.get(id).getStatus()).isEqualTo("cancelled");
        assertError(() -> service.get("alice", id, null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertError(() -> service.join("bob", "Bob", id, null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertThat(service.list("bob", true)).isEmpty();
    }

    // --- get / list ---

    @Test
    void getRespectsVisibility() {
        String publicId = createPublic("alice");
        Map<String, Object> priv = service.create("alice", "Alice", body("workouts", 5, 7, false));
        String privateId = (String) priv.get("id");

        Map<String, Object> publicView = service.get("bob", publicId, null);
        assertThat(publicView.get("isParticipating")).isEqualTo(false);
        assertThat(publicView.get("userProgress")).isNull();

        assertError(() -> service.get("bob", privateId, null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        Map<String, Object> preview = service.get("bob", privateId, (String) priv.get("inviteCode"));
        assertThat(preview.get("isParticipating")).isEqualTo(false);
        assertThat(preview).doesNotContainKey("inviteCode");
    }

    @Test
    void listReturnsOwnChallengesAndPublicOnesWhenAsked() {
        String mine = createPublic("bob");
        String joinable = createPublic("alice");
        service.create("alice", "Alice", body("workouts", 5, 7, false)); // private, not bob's
        Map<String, Object> shortOne = body("workouts", 1, 1, true);
        shortOne.put("title", "Short one");
        String ended = (String) service.create("alice", "Alice", shortOne).get("id");
        clock.advance(Duration.ofDays(2));

        assertThat(ids(service.list("bob", false))).containsExactly(mine);
        assertThat(ids(service.list("bob", true))).containsExactlyInAnyOrder(mine, joinable);
        // Alice sees her ended challenge as completed, and the change is stored for the listener.
        Map<String, Object> aliceEnded = service.list("alice", false).stream()
                .filter(v -> ended.equals(v.get("id"))).findFirst().orElseThrow();
        assertThat(aliceEnded.get("status")).isEqualTo("completed");
        assertThat(repo.challenges.get(ended).getStatus()).isEqualTo("completed");
    }

    @Test
    void statusTransitionIsPersisted() {
        Map<String, Object> req = body("workouts", 5, 7, true);
        req.put("startDate", "2026-12-02T12:00:00Z");
        String id = (String) service.create("alice", "Alice", req).get("id");
        clock.advance(Duration.ofDays(1));

        assertThat(service.get("alice", id, null).get("status")).isEqualTo("active");
        assertThat(repo.challenges.get(id).getStatus()).isEqualTo("active");
        assertThat(repo.challenges.get(id).getLastUpdate()).isEqualTo("Challenge has started");
    }

    @Test
    void publicListSkipsEndedChallengesSoJoinableOnesFit() {
        Map<String, Object> shortOne = body("workouts", 1, 1, true);
        for (int i = 0; i < ChallengeService.PUBLIC_LIST_LIMIT; i++) {
            service.create("alice", "Alice", shortOne);
        }
        clock.advance(Duration.ofDays(2));
        String joinable = createPublic("alice");

        assertThat(ids(service.list("bob", true))).containsExactly(joinable);
    }

    @Test
    void listReadsOnlyTheViewersOwnProgress() {
        String id = (String) service.create("alice", "Alice", body("steps", 10000, 7, true)).get("id");
        service.join("bob", "Bob", id, null);
        service.reportProgress("alice", id, 300);
        service.reportProgress("bob", id, 900);
        int before = repo.allProgressReads;

        Map<String, Object> view = service.list("alice", true).get(0);

        assertThat(view.get("userProgress")).isEqualTo(300.0);
        assertThat(repo.allProgressReads).isEqualTo(before);
    }

    @Test
    void listReadsViewersActivityOnceAcrossChallengeWindows() {
        String early = createPublic("alice");
        Map<String, Object> later = body("distance", 10, 7, true);
        later.put("startDate", "2027-01-15");
        String lateId = (String) service.create("alice", "Alice", later).get("id");
        activityReads.clear();

        service.list("alice", false);

        assertThat(activityReads).hasSize(1);
        assertThat(activityReads.get(0)).containsExactly("alice",
                repo.challenges.get(early).getStartDate(), repo.challenges.get(lateId).getEndDate());
    }

    @Test
    void leaveDeletesTheLeaversSelfReportedProgress() {
        String id = (String) service.create("alice", "Alice", body("steps", 10000, 7, true)).get("id");
        service.join("bob", "Bob", id, null);
        service.reportProgress("bob", id, 5000);

        assertThat(service.leave("bob", id)).isTrue();

        assertThat(repo.findProgress(id, "bob")).isEmpty();
        service.join("bob", "Bob", id, null);
        assertThat(service.get("bob", id, null).get("userProgress")).isEqualTo(0.0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "a/b", "/"})
    void malformedIdsAreNotFound(String id) {
        assertError(() -> service.get("alice", id, null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertError(() -> service.join("alice", "Alice", id, null), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertError(() -> service.leave("alice", id), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertError(() -> service.leaderboard("alice", id), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
        assertError(() -> service.reportProgress("alice", id, 1), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
    }

    // --- scheduled status sweep ---

    @Test
    void sweepMovesStatusesOnWithoutAnyApiCall() {
        Map<String, Object> soon = body("workouts", 5, 7, true);
        soon.put("startDate", "2026-12-02T12:00:00Z");
        String starting = (String) service.create("alice", "Alice", soon).get("id");
        Map<String, Object> shortOne = body("workouts", 1, 1, true);
        String ending = (String) service.create("alice", "Alice", shortOne).get("id");
        Map<String, Object> skipped = body("workouts", 1, 1, true);
        skipped.put("startDate", "2026-12-01T13:00:00Z");
        String startsAndEnds = (String) service.create("alice", "Alice", skipped).get("id");
        String running = createPublic("alice");

        clock.advance(Duration.ofDays(1).plusHours(2));
        assertThat(service.advanceStatuses()).isEqualTo(3);

        assertThat(repo.challenges.get(starting).getStatus()).isEqualTo("active");
        assertThat(repo.challenges.get(starting).getLastUpdate()).isEqualTo("Challenge has started");
        assertThat(repo.challenges.get(ending).getStatus()).isEqualTo("completed");
        assertThat(repo.challenges.get(ending).getLastUpdate()).isEqualTo("Challenge has ended");
        assertThat(repo.challenges.get(startsAndEnds).getStatus()).isEqualTo("completed");
        assertThat(repo.challenges.get(running).getStatus()).isEqualTo("active");

        int writes = repo.updateWrites;
        assertThat(service.advanceStatuses()).isZero();
        assertThat(repo.updateWrites).isEqualTo(writes);
    }

    @Test
    void sweepLeavesTerminalChallengesAlone() {
        String cancelled = createPublic("alice");
        service.leave("alice", cancelled);
        String ended = (String) service.create("alice", "Alice", body("workouts", 1, 1, true)).get("id");
        clock.advance(Duration.ofDays(2));
        service.advanceStatuses();
        int writes = repo.updateWrites;

        clock.advance(Duration.ofDays(60));
        assertThat(service.advanceStatuses()).isZero();

        assertThat(repo.updateWrites).isEqualTo(writes);
        assertThat(repo.challenges.get(cancelled).getStatus()).isEqualTo("cancelled");
        assertThat(repo.challenges.get(ended).getStatus()).isEqualTo("completed");
    }

    @Test
    void sweepCarriesOnPastAChallengeThatFailsToSave() {
        Map<String, Object> shortOne = body("workouts", 1, 1, true);
        String first = (String) service.create("alice", "Alice", shortOne).get("id");
        String second = (String) service.create("alice", "Alice", shortOne).get("id");
        InMemoryChallengeRepository failing = new InMemoryChallengeRepository() {
            @Override
            public synchronized Optional<Challenge> update(String id, UnaryOperator<Challenge> mutator) {
                if (id.equals(first)) throw new IllegalStateException("write failed");
                return super.update(id, mutator);
            }
        };
        failing.challenges.putAll(repo.challenges);
        ChallengeService sweeping = new ChallengeService(failing, (uid, from, to) -> List.of(), clock);
        clock.advance(Duration.ofDays(2));

        assertThat(sweeping.advanceStatuses()).isEqualTo(1);
        assertThat(failing.challenges.get(second).getStatus()).isEqualTo("completed");
        assertThat(failing.challenges.get(first).getStatus()).isEqualTo("active");
    }

    // --- progress & leaderboard ---

    @Test
    void workoutLeaderboardCountsActivityInsideWindowAndRanksTies() {
        String id = createPublic("alice");
        clock.advance(Duration.ofMinutes(1));
        service.join("bob", "Bob", id, null);
        clock.advance(Duration.ofMinutes(1));
        service.join("carol", "Carol", id, null);
        clock.advance(Duration.ofMinutes(1));
        service.join("dave", "Dave", id, null);

        activities.put("alice", List.of(at(1), at(2)));
        activities.put("bob", List.of(at(1), at(2), at(3), at(-1), at(31))); // two outside the window
        activities.put("carol", List.of(at(1), at(5)));

        Map<String, Object> result = service.leaderboard("carol", id);
        List<Map<String, Object>> rows = rows(result);

        assertThat(rows).extracting(r -> r.get("userId")).containsExactly("bob", "alice", "carol", "dave");
        assertThat(rows).extracting(r -> r.get("rank")).containsExactly(1, 2, 2, 4);
        assertThat(rows).extracting(r -> r.get("progress")).containsExactly(3.0, 2.0, 2.0, 0.0);
        assertThat(rows.get(0).get("percent")).isEqualTo(30);
        assertThat(rows.get(2).get("isMe")).isEqualTo(true);
        assertThat(rows.get(1).get("name")).isEqualTo("Alice");
        @SuppressWarnings("unchecked")
        Map<String, Object> challenge = (Map<String, Object>) result.get("challenge");
        assertThat(challenge.get("userProgress")).isEqualTo(2.0);
    }

    @Test
    void leaderboardReadsEachParticipantOnlyForTheChallengeWindow() {
        String id = createPublic("alice");
        service.join("bob", "Bob", id, null);
        service.join("carol", "Carol", id, null);
        Challenge c = repo.challenges.get(id);
        activityReads.clear();

        rows(service.leaderboard("alice", id));

        List<List<Object>> participantReads = new ArrayList<>(activityReads);
        // Three participant reads, plus the viewer's own for the challenge view.
        assertThat(participantReads).hasSize(4);
        assertThat(participantReads).allSatisfy(r -> {
            assertThat(r.get(1)).isEqualTo(c.getStartDate());
            assertThat(r.get(2)).isEqualTo(c.getEndDate());
        });
        assertThat(participantReads).extracting(r -> r.get(0)).contains("alice", "bob", "carol");
    }

    @Test
    void leaderboardStorageFailureSurfacesUnwrapped() {
        String id = createPublic("alice");
        service.join("bob", "Bob", id, null);
        ChallengeService failing = new ChallengeService(repo, (uid, from, to) -> {
            if (uid.equals("bob")) throw new IllegalStateException("read sessions failed");
            return List.of();
        }, clock);

        assertThatThrownBy(() -> failing.leaderboard("alice", id))
                .isInstanceOf(IllegalStateException.class).hasMessage("read sessions failed");
    }

    @Test
    void distanceProgressSumsKilometres() {
        String id = (String) service.create("alice", "Alice", body("distance", 10, 30, true)).get("id");
        activities.put("alice", List.of(
                new Activity(T0.plus(Duration.ofDays(1)), 5.25),
                new Activity(T0.plus(Duration.ofDays(2)), 6.0),
                new Activity(T0.plus(Duration.ofDays(3)), 0)));
        Map<String, Object> view = service.get("alice", id, null);
        assertThat(view.get("userProgress")).isEqualTo(11.25);
        assertThat(view.get("isCompleted")).isEqualTo(true);
        assertThat(view.get("progressSource")).isEqualTo("activity");
    }

    @Test
    void leaderboardIsForParticipantsOnly() {
        String publicId = createPublic("alice");
        String privateId = (String) service.create("alice", "Alice", body("workouts", 5, 7, false)).get("id");

        assertError(() -> service.leaderboard("bob", publicId), HttpStatus.FORBIDDEN, "NOT_A_PARTICIPANT");
        assertError(() -> service.leaderboard("bob", privateId), HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND");
    }

    @Test
    void selfReportedProgressFeedsViewAndLeaderboard() {
        String id = (String) service.create("alice", "Alice", body("steps", 10000, 7, true)).get("id");
        service.join("bob", "Bob", id, null);

        Map<String, Object> view = service.reportProgress("bob", id, 12000);
        assertThat(view.get("userProgress")).isEqualTo(12000.0);
        assertThat(view.get("isCompleted")).isEqualTo(true);
        service.reportProgress("alice", id, "4000.5");
        service.reportProgress("alice", id, 4500); // replaces, doesn't add

        List<Map<String, Object>> rows = rows(service.leaderboard("alice", id));
        assertThat(rows).extracting(r -> r.get("userId")).containsExactly("bob", "alice");
        assertThat(rows).extracting(r -> r.get("progress")).containsExactly(12000.0, 4500.0);
        assertThat(service.get("alice", id, null).get("userProgress")).isEqualTo(4500.0);
    }

    @Test
    void reportProgressRules() {
        String workouts = createPublic("alice");
        String steps = (String) service.create("alice", "Alice", body("steps", 10000, 7, true)).get("id");

        assertError(() -> service.reportProgress("alice", workouts, 3), HttpStatus.BAD_REQUEST, "PROGRESS_FROM_ACTIVITY");
        assertError(() -> service.reportProgress("bob", steps, 3), HttpStatus.FORBIDDEN, "NOT_A_PARTICIPANT");
        assertError(() -> service.reportProgress("alice", steps, -1), HttpStatus.BAD_REQUEST, "INVALID_PROGRESS");
        assertError(() -> service.reportProgress("alice", steps, "lots"), HttpStatus.BAD_REQUEST, "INVALID_PROGRESS");
        assertError(() -> service.reportProgress("alice", steps, null), HttpStatus.BAD_REQUEST, "INVALID_PROGRESS");
        clock.advance(Duration.ofDays(8));
        assertError(() -> service.reportProgress("alice", steps, 5), HttpStatus.CONFLICT, "CHALLENGE_NOT_ACTIVE");
    }

    // --- helpers ---

    private String createPublic(String uid) {
        return (String) service.create(uid, Character.toUpperCase(uid.charAt(0)) + uid.substring(1),
                body("workouts", 10, 30, true)).get("id");
    }

    private static Map<String, Object> body(String type, Object target, Object duration, boolean isPublic) {
        Map<String, Object> m = new HashMap<>();
        m.put("title", "Ten workouts");
        m.put("description", "Log ten sessions");
        m.put("type", type);
        m.put("target", target);
        m.put("duration", duration);
        m.put("isPublic", isPublic);
        return m;
    }

    private static Activity at(int dayOffset) {
        return new Activity(T0.plus(Duration.ofDays(dayOffset)).plusSeconds(60), 0);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> leaderboard) {
        return (List<Map<String, Object>>) leaderboard.get("leaderboard");
    }

    private static List<Object> ids(List<Map<String, Object>> views) {
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> v : views) out.add(v.get("id"));
        return out;
    }

    private static void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ChallengeException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(status);
            assertThat(e.getCode()).isEqualTo(code);
        });
    }

    /** A clock tests can move forward. */
    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) { this.now = now; }

        void advance(Duration d) { now = now.plus(d); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}

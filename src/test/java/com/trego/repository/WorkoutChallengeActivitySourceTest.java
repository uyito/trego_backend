package com.trego.repository;

import com.trego.model.RunRecord;
import com.trego.model.WorkoutSession;
import com.trego.repository.ChallengeActivitySource.Activity;
import com.trego.service.InMemoryMetricsRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkoutChallengeActivitySourceTest {

    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-08T00:00:00Z");

    @Test
    void returnsOnlyCompletedActivityInsideTheWindow() throws Exception {
        InMemoryMetricsRepository metrics = new InMemoryMetricsRepository();
        metrics.runsByUser.put("alice", List.of(
                new RunRecord("before", 3, 1000, FROM.minusSeconds(1)),
                new RunRecord("first", 5, 1000, FROM),
                new RunRecord("at-end", 7, 1000, TO)));
        WorkoutSessionRepository sessions = mock(WorkoutSessionRepository.class);
        when(sessions.findByUserId("alice")).thenReturn(List.of(
                session(true, Instant.parse("2026-12-03T10:00:00Z"), 2.5),
                session(false, Instant.parse("2026-12-03T11:00:00Z"), 9.0),
                session(true, Instant.parse("2026-11-20T10:00:00Z"), 4.0)));

        List<Activity> out = new WorkoutChallengeActivitySource(metrics, sessions).activities("alice", FROM, TO);

        assertThat(out).containsExactlyInAnyOrder(
                new Activity(FROM, 5), new Activity(Instant.parse("2026-12-03T10:00:00Z"), 2.5));
    }

    private static WorkoutSession session(boolean completed, Instant at, double km) {
        WorkoutSession s = new WorkoutSession();
        s.setCompleted(completed);
        s.setStartTime(LocalDateTime.ofInstant(at, ZoneId.systemDefault()));
        s.setDistance(km);
        return s;
    }
}

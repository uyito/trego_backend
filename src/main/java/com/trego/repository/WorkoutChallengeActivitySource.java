package com.trego.repository;

import com.trego.model.RunRecord;
import com.trego.model.WorkoutSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * {@link ChallengeActivitySource} over the two activity stores the backend already has: GPS runs
 * at {@code users/{uid}/runs} (read through {@link MetricsRepository}, distance in km) and manually
 * logged sessions in {@code workoutSessions} (completed ones only; {@code distance} in km when the
 * activity has one). The app records these separately, so nothing is counted twice.
 */
@Component
public class WorkoutChallengeActivitySource implements ChallengeActivitySource {

    private final MetricsRepository metrics;
    private final WorkoutSessionRepository sessions;

    @Autowired
    public WorkoutChallengeActivitySource(MetricsRepository metrics, WorkoutSessionRepository sessions) {
        this.metrics = metrics;
        this.sessions = sessions;
    }

    @Override
    public List<Activity> activities(String uid) {
        List<Activity> out = new ArrayList<>();
        for (RunRecord run : metrics.readRuns(uid)) {
            if (run.getStartTime() != null) {
                out.add(new Activity(run.getStartTime(), Math.max(0, run.getDistanceKm())));
            }
        }
        try {
            for (WorkoutSession s : sessions.findByUserId(uid)) {
                if (!s.isCompleted()) continue;
                LocalDateTime when = s.getStartTime() != null ? s.getStartTime() : s.getCreatedAt();
                if (when == null) continue;
                double km = s.getDistance() != null ? Math.max(0, s.getDistance()) : 0;
                // BaseEntity stores LocalDateTime in the server's default zone.
                out.add(new Activity(when.atZone(ZoneId.systemDefault()).toInstant(), km));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("read sessions interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("read sessions failed", e);
        }
        return out;
    }
}

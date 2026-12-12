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
 *
 * <p>Runs are range-queried on their {@code startTime} Timestamp. Sessions can't be: their
 * {@code startTime} is a server-local date-time string that is sometimes missing (then
 * {@code createdAt} is used), so they are read by {@code userId} and filtered to the window here.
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
    public List<Activity> activities(String uid, Instant from, Instant to) {
        List<Activity> out = new ArrayList<>();
        for (RunRecord run : metrics.readRunsBetween(uid, from, to)) {
            if (run.getStartTime() != null) {
                out.add(new Activity(run.getStartTime(), Math.max(0, run.getDistanceKm())));
            }
        }
        try {
            for (WorkoutSession s : sessions.findByUserId(uid)) {
                if (!s.isCompleted()) continue;
                LocalDateTime when = s.getStartTime() != null ? s.getStartTime() : s.getCreatedAt();
                if (when == null) continue;
                // BaseEntity stores LocalDateTime in the server's default zone.
                Instant at = when.atZone(ZoneId.systemDefault()).toInstant();
                if (at.isBefore(from) || !at.isBefore(to)) continue;
                double km = s.getDistance() != null ? Math.max(0, s.getDistance()) : 0;
                out.add(new Activity(at, km));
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

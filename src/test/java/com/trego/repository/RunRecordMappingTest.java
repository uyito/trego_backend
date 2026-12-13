package com.trego.repository;

import com.google.cloud.Timestamp;
import com.trego.model.RunRecord;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Runs are written by the app's Run.toMap (lib/tracker/run_model.dart). */
class RunRecordMappingTest {

    private static final Instant START = Instant.parse("2026-12-13T08:00:00Z");

    private Map<String, Object> appRun() {
        Map<String, Object> m = new HashMap<>();
        m.put("userId", "u1");
        m.put("startTime", Timestamp.ofTimeSecondsAndNanos(START.getEpochSecond(), 0));
        m.put("durationSeconds", 1453L); // Firestore returns whole numbers as Long
        m.put("distance", 5.2);
        m.put("averagePace", 4.66);
        return m;
    }

    @Test
    void readsTheFieldsTheAppWrites() {
        RunRecord r = FirestoreMetricsRepository.toRunRecord("run1", appRun());
        assertNotNull(r);
        assertEquals("run1", r.getRunId());
        assertEquals(5.2, r.getDistanceKm());
        assertEquals(1_453_000L, r.getDurationMs());
        assertEquals(START, r.getStartTime());
    }

    @Test
    void fallsBackToLegacyMillisecondDuration() {
        Map<String, Object> m = appRun();
        m.remove("durationSeconds");
        m.put("duration", 600_000L);
        assertEquals(600_000L, FirestoreMetricsRepository.toRunRecord("r", m).getDurationMs());
    }

    @Test
    void prefersDurationSecondsWhenBothArePresent() {
        Map<String, Object> m = appRun();
        m.put("duration", 1L);
        assertEquals(1_453_000L, FirestoreMetricsRepository.toRunRecord("r", m).getDurationMs());
    }

    @Test
    void missingDistanceOrDurationCountsAsZero() {
        Map<String, Object> m = appRun();
        m.remove("durationSeconds");
        m.remove("distance");
        RunRecord r = FirestoreMetricsRepository.toRunRecord("r", m);
        assertEquals(0.0, r.getDistanceKm());
        assertEquals(0L, r.getDurationMs());
    }

    @Test
    void negativeOrNonFiniteValuesCountAsZero() {
        Map<String, Object> m = appRun();
        m.put("distance", Double.NaN);
        m.put("durationSeconds", -5);
        RunRecord r = FirestoreMetricsRepository.toRunRecord("r", m);
        assertEquals(0.0, r.getDistanceKm());
        assertEquals(0L, r.getDurationMs());
    }

    @Test
    void wholeNumberDoubleDurationIsRead() {
        Map<String, Object> m = appRun();
        m.put("durationSeconds", 1453.0);
        assertEquals(1_453_000L, FirestoreMetricsRepository.toRunRecord("r", m).getDurationMs());
    }

    @Test
    void nullDurationSecondsFallsBackToLegacyDuration() {
        Map<String, Object> m = appRun();
        m.put("durationSeconds", null);
        m.put("duration", 600_000L);
        assertEquals(600_000L, FirestoreMetricsRepository.toRunRecord("r", m).getDurationMs());
    }

    @Test
    void infiniteOrImpossiblyLargeValuesCountAsZero() {
        Map<String, Object> m = appRun();
        m.put("distance", Double.POSITIVE_INFINITY);
        m.put("durationSeconds", Double.POSITIVE_INFINITY);
        RunRecord r = FirestoreMetricsRepository.toRunRecord("r", m);
        assertEquals(0.0, r.getDistanceKm());
        assertEquals(0L, r.getDurationMs());

        m.put("distance", 5_000.0);              // over 1000 km
        m.put("durationSeconds", 9_300_000_000_000_000L); // would overflow ms
        r = FirestoreMetricsRepository.toRunRecord("r", m);
        assertEquals(0.0, r.getDistanceKm());
        assertEquals(0L, r.getDurationMs());

        m.remove("durationSeconds");
        m.put("duration", Double.POSITIVE_INFINITY);
        assertEquals(0L, FirestoreMetricsRepository.toRunRecord("r", m).getDurationMs());

        m.put("duration", 8L * 24 * 60 * 60 * 1000); // 8 days
        assertEquals(0L, FirestoreMetricsRepository.toRunRecord("r", m).getDurationMs());
    }

    @Test
    void runWithoutTimestampStartIsSkipped() {
        Map<String, Object> m = appRun();
        m.put("startTime", "2026-12-13T08:00:00Z");
        assertNull(FirestoreMetricsRepository.toRunRecord("r", m));
        m.remove("startTime");
        assertNull(FirestoreMetricsRepository.toRunRecord("r", m));
        assertNull(FirestoreMetricsRepository.toRunRecord("r", null));
    }
}

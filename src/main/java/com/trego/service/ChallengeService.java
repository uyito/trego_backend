package com.trego.service;

import com.trego.model.Challenge;
import com.trego.repository.ChallengeActivitySource;
import com.trego.repository.ChallengeRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Challenge business logic. Builds per-viewer view-models (flat maps) with the keys the Flutter
 * {@code ChallengesScreen} reads: {@code id, title, description, type, target, duration,
 * participantsCount, isParticipating, isCreator, isPublic, status, userProgress, maxParticipants}.
 *
 * <p><b>Visibility:</b> a challenge is visible to its participants, to everyone when public, and to
 * anyone holding its invite code when private. Anything else reads as "not found" so private
 * challenges don't leak.
 *
 * <p><b>Progress:</b> {@code workouts} and {@code distance} are derived from the activity the backend
 * already stores (GPS runs + completed logged sessions inside the challenge window). The app does
 * not send steps, calories or weight to the backend, so {@code steps}, {@code calories} and
 * {@code weight_loss} use progress each participant reports themselves.
 *
 * <p><b>Leaving:</b> anyone may leave until the challenge ends (afterwards the standings are
 * frozen). When the creator leaves, the longest-standing remaining participant becomes the
 * creator; when the last participant leaves, the challenge is cancelled and disappears. Leaving
 * drops the leaver's self-reported progress.
 *
 * <p><b>Status</b> is written back whenever an endpoint reads a challenge, and by
 * {@link #advanceStatuses()}, which {@link ChallengeStatusSweeper} runs on a schedule so the app's
 * realtime listener sees starts and ends even when nobody opens the challenge.
 */
@Service
public class ChallengeService {

    public static final String TYPE_WORKOUTS = "workouts";
    public static final String TYPE_STEPS = "steps";
    public static final String TYPE_DISTANCE = "distance";
    public static final String TYPE_CALORIES = "calories";
    public static final String TYPE_WEIGHT_LOSS = "weight_loss";

    static final Map<String, String> UNITS = Map.of(
            TYPE_WORKOUTS, "workouts",
            TYPE_STEPS, "steps",
            TYPE_DISTANCE, "km",
            TYPE_CALORIES, "calories",
            TYPE_WEIGHT_LOSS, "kg");
    static final Set<String> DERIVED_TYPES = Set.of(TYPE_WORKOUTS, TYPE_DISTANCE);

    static final int TITLE_MIN = 3;
    static final int TITLE_MAX = 80;
    static final int DESCRIPTION_MAX = 500;
    static final int MAX_TARGET = 10_000_000;
    static final int MAX_DURATION_DAYS = 365;
    static final int MAX_START_AHEAD_DAYS = 90;
    /** Hard cap on participants, also the default when maxParticipants is not set. */
    static final int MAX_PARTICIPANTS = 100;
    static final int PUBLIC_LIST_LIMIT = 100;
    /** Most challenges of each kind (due to start, due to end) one sweep moves on. */
    static final int SWEEP_BATCH = 500;
    /** Parallel activity reads for one leaderboard. */
    static final int LEADERBOARD_READ_THREADS = 8;

    private static final Logger logger = LoggerFactory.getLogger(ChallengeService.class);

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I
    private static final int CODE_LENGTH = 8;

    private final ChallengeRepository repo;
    private final ChallengeActivitySource activity;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final ExecutorService activityReads = Executors.newFixedThreadPool(LEADERBOARD_READ_THREADS, r -> {
        Thread t = new Thread(r, "challenge-activity-read");
        t.setDaemon(true);
        return t;
    });

    @Autowired
    public ChallengeService(ChallengeRepository repo, ChallengeActivitySource activity) {
        this(repo, activity, Clock.systemUTC());
    }

    public ChallengeService(ChallengeRepository repo, ChallengeActivitySource activity, Clock clock) {
        this.repo = repo;
        this.activity = activity;
        this.clock = clock;
    }

    @PreDestroy
    void shutdown() {
        activityReads.shutdownNow();
    }

    // --- endpoints ---

    /** Validates the request, stores the challenge and joins the creator to it. */
    public Map<String, Object> create(String uid, String name, Map<String, Object> req) {
        Instant now = clock.instant();
        String title = trimmed(req.get("title"));
        if (title == null || title.length() < TITLE_MIN || title.length() > TITLE_MAX) {
            throw bad("INVALID_TITLE", "Title must be " + TITLE_MIN + " to " + TITLE_MAX + " characters");
        }
        String description = trimmed(req.get("description"));
        if (description != null && description.length() > DESCRIPTION_MAX) {
            throw bad("INVALID_DESCRIPTION", "Description must be at most " + DESCRIPTION_MAX + " characters");
        }
        String type = trimmed(req.get("type"));
        type = type == null ? null : type.toLowerCase(Locale.ROOT);
        if (type == null || !UNITS.containsKey(type)) {
            throw bad("INVALID_TYPE", "Type must be one of workouts, steps, distance, calories, weight_loss");
        }
        Long target = wholeNumber(req.get("target"));
        if (target == null || target < 1 || target > MAX_TARGET) {
            throw bad("INVALID_TARGET", "Target must be a whole number from 1 to " + MAX_TARGET);
        }
        Long duration = wholeNumber(req.get("duration"));
        if (duration == null || duration < 1 || duration > MAX_DURATION_DAYS) {
            throw bad("INVALID_DURATION", "Duration must be a whole number of days from 1 to " + MAX_DURATION_DAYS);
        }
        Instant start = now;
        Object rawStart = req.get("startDate");
        if (rawStart != null && !rawStart.toString().isBlank()) {
            start = parseDate(rawStart.toString().trim());
            if (start == null
                    || start.isBefore(now.minus(Duration.ofDays(1)))
                    || start.isAfter(now.plus(Duration.ofDays(MAX_START_AHEAD_DAYS)))) {
                throw bad("INVALID_START_DATE", "startDate must be an ISO-8601 date from yesterday to "
                        + MAX_START_AHEAD_DAYS + " days ahead");
            }
        }
        Boolean isPublic = bool(req.get("isPublic"));
        if (req.get("isPublic") != null && isPublic == null) {
            throw bad("INVALID_VISIBILITY", "isPublic must be true or false");
        }
        Integer maxParticipants = null;
        if (req.get("maxParticipants") != null) {
            Long max = wholeNumber(req.get("maxParticipants"));
            if (max == null || max < 2 || max > MAX_PARTICIPANTS) {
                throw bad("INVALID_MAX_PARTICIPANTS", "maxParticipants must be from 2 to " + MAX_PARTICIPANTS);
            }
            maxParticipants = max.intValue();
        }

        Challenge c = new Challenge();
        c.setTitle(title);
        c.setDescription(description != null ? description : "");
        c.setType(type);
        c.setTarget(target.intValue());
        c.setDurationDays(duration.intValue());
        c.setStartDate(start);
        c.setEndDate(start.plus(Duration.ofDays(duration)));
        c.setPublic(isPublic == null || isPublic);
        c.setMaxParticipants(maxParticipants);
        c.setCreatorId(uid);
        c.setCreatorName(name);
        c.addParticipant(uid, name, now);
        c.setStatus(computeStatus(c, now));
        c.setLastUpdate("Challenge created by " + name);
        if (!c.isPublic()) {
            c.setInviteCode(newInviteCode());
        }
        c.setCreatedAt(now);
        Challenge saved = repo.create(c);
        return view(saved, uid, new ProgressLookup(uid));
    }

    /** The user's challenges (any status), plus joinable public ones when includePublic is set. */
    public List<Map<String, Object>> list(String uid, boolean includePublic) {
        Map<String, Challenge> byId = new LinkedHashMap<>();
        for (Challenge c : repo.findByParticipant(uid)) {
            if (!isCancelled(c)) byId.put(c.getId(), c);
        }
        if (includePublic) {
            Instant now = clock.instant();
            for (Challenge c : repo.findPublic(now, PUBLIC_LIST_LIMIT)) {
                if (isCancelled(c) || byId.containsKey(c.getId())) continue;
                if (Challenge.STATUS_COMPLETED.equals(computeStatus(c, now))) continue;
                byId.put(c.getId(), c);
            }
        }
        List<Challenge> challenges = new ArrayList<>();
        for (Challenge c : byId.values()) {
            challenges.add(withFreshStatus(c));
        }
        challenges.sort(Comparator.comparing(Challenge::getCreatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        ProgressLookup progress = new ProgressLookup(uid);
        for (Challenge c : challenges) {
            if (c.isParticipant(uid)) progress.cover(c); // one activity read spans every window
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Challenge c : challenges) {
            out.add(view(c, uid, progress));
        }
        return out;
    }

    /** One challenge, if the viewer may see it (participant, public, or holding the invite code). */
    public Map<String, Object> get(String uid, String id, String inviteCode) {
        Challenge c = requireVisible(id, uid, inviteCode);
        return view(c, uid, new ProgressLookup(uid));
    }

    /**
     * Joins the viewer. Idempotent: joining again returns the challenge unchanged. Public challenges
     * are open; private ones need the invite code. Not allowed once the end date has passed or the
     * challenge is full.
     */
    public Map<String, Object> join(String uid, String name, String id, String inviteCode) {
        requireAddressable(id);
        Instant now = clock.instant();
        String code = normalizeCode(inviteCode);
        Challenge c = repo.update(id, cur -> {
            if (isCancelled(cur)) throw notFound();
            if (cur.isParticipant(uid)) return null;
            boolean allowed = cur.isPublic() || (code != null && code.equals(cur.getInviteCode()));
            if (!allowed) throw notFound();
            if (!now.isBefore(cur.getEndDate())) {
                throw new ChallengeException(HttpStatus.CONFLICT, "CHALLENGE_ENDED", "This challenge has ended");
            }
            if (cur.getParticipants().size() >= capacity(cur)) {
                throw new ChallengeException(HttpStatus.CONFLICT, "CHALLENGE_FULL", "This challenge is full");
            }
            cur.addParticipant(uid, name, now);
            cur.setStatus(computeStatus(cur, now));
            cur.setLastUpdate(name + " joined");
            return cur;
        }).orElseThrow(ChallengeService::notFound);
        return view(withFreshStatus(c), uid, new ProgressLookup(uid));
    }

    /**
     * Removes the viewer. Idempotent: leaving a challenge you are not in succeeds with
     * {@code left=false}. Not allowed after the end date, so final standings stay intact.
     */
    public boolean leave(String uid, String id) {
        requireAddressable(id);
        Instant now = clock.instant();
        AtomicBoolean left = new AtomicBoolean(false);
        Challenge after = repo.update(id, cur -> {
            left.set(false);
            if (isCancelled(cur)) throw notFound();
            if (!cur.isParticipant(uid)) {
                if (!cur.isPublic()) throw notFound();
                return null;
            }
            if (!now.isBefore(cur.getEndDate())) {
                throw new ChallengeException(HttpStatus.CONFLICT, "CHALLENGE_ENDED",
                        "You can't leave a challenge that has ended");
            }
            String leaver = memberName(cur, uid);
            cur.removeParticipant(uid);
            if (cur.getParticipants().isEmpty()) {
                cur.setStatus(Challenge.STATUS_CANCELLED);
                cur.setLastUpdate("Challenge cancelled");
            } else if (uid.equals(cur.getCreatorId())) {
                String next = cur.getParticipants().stream()
                        .min(Comparator.comparing((String p) -> joinedAt(cur, p),
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .orElseThrow();
                cur.setCreatorId(next);
                cur.setCreatorName(memberName(cur, next));
                cur.setLastUpdate(leaver + " left; " + memberName(cur, next) + " now leads the challenge");
            } else {
                cur.setLastUpdate(leaver + " left");
            }
            left.set(true);
            return cur;
        }).orElseThrow(ChallengeService::notFound);
        if (left.get() && !DERIVED_TYPES.contains(after.getType())) {
            repo.deleteProgress(id, uid);
        }
        return left.get();
    }

    /** Participants ranked by progress (ties share a rank, earlier joiners listed first). */
    public Map<String, Object> leaderboard(String uid, String id) {
        Challenge c = requireVisible(id, uid, null);
        if (!c.isParticipant(uid)) {
            throw new ChallengeException(HttpStatus.FORBIDDEN, "NOT_A_PARTICIPANT",
                    "Join the challenge to see its leaderboard");
        }
        Map<String, Double> selfReported = DERIVED_TYPES.contains(c.getType())
                ? Map.of() : repo.findProgress(c.getId());
        Map<String, Double> progressByUid = DERIVED_TYPES.contains(c.getType())
                ? derivedProgressByParticipant(c) : selfReported;
        record Entry(String userId, double progress, Instant joinedAt) {}
        List<Entry> entries = new ArrayList<>();
        for (String p : c.getParticipants()) {
            entries.add(new Entry(p, round2(progressByUid.getOrDefault(p, 0.0)), joinedAt(c, p)));
        }
        entries.sort(Comparator.comparingDouble(Entry::progress).reversed()
                .thenComparing(Entry::joinedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Entry::userId));
        List<Map<String, Object>> rows = new ArrayList<>();
        int rank = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (i == 0 || e.progress() != entries.get(i - 1).progress()) {
                rank = i + 1; // ties share a rank: 1, 2, 2, 4
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("rank", rank);
            row.put("userId", e.userId());
            row.put("name", memberName(c, e.userId()));
            row.put("progress", e.progress());
            row.put("percent", percent(e.progress(), c.getTarget()));
            row.put("isCompleted", e.progress() >= c.getTarget());
            row.put("isMe", e.userId().equals(uid));
            row.put("joinedAt", iso(e.joinedAt()));
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("challenge", view(c, uid, new ProgressLookup(uid)));
        out.put("leaderboard", rows);
        return out;
    }

    /**
     * Sets the viewer's own total for a self-reported challenge (steps, calories, weight_loss).
     * The value replaces the previous one, so retries are harmless.
     */
    public Map<String, Object> reportProgress(String uid, String id, Object rawValue) {
        Challenge c = requireVisible(id, uid, null);
        if (!c.isParticipant(uid)) {
            throw new ChallengeException(HttpStatus.FORBIDDEN, "NOT_A_PARTICIPANT",
                    "Only participants can report progress");
        }
        if (DERIVED_TYPES.contains(c.getType())) {
            throw bad("PROGRESS_FROM_ACTIVITY",
                    "Progress for " + c.getType() + " challenges comes from your recorded activity");
        }
        if (!Challenge.STATUS_ACTIVE.equals(c.getStatus())) {
            throw new ChallengeException(HttpStatus.CONFLICT, "CHALLENGE_NOT_ACTIVE",
                    "Progress can only be reported while the challenge is active");
        }
        Double value = number(rawValue);
        if (value == null || value < 0 || value > MAX_TARGET) {
            throw bad("INVALID_PROGRESS", "value must be a number from 0 to " + MAX_TARGET);
        }
        repo.saveProgress(c.getId(), uid, value, clock.instant());
        ProgressLookup lookup = new ProgressLookup(uid);
        lookup.override(c.getId(), value);
        return view(c, uid, lookup);
    }

    /**
     * Writes the current status of every challenge whose start or end date has passed since its
     * status was last stored (upcoming→active, active→completed, or upcoming→completed), with a
     * {@code lastUpdate} note. Only non-terminal challenges are read. One failing challenge doesn't
     * stop the rest; it is retried on the next sweep. Returns how many changed.
     */
    public int advanceStatuses() {
        Instant now = clock.instant();
        int changed = 0;
        for (Challenge c : repo.findDueForStatusChange(now, SWEEP_BATCH)) {
            try {
                Challenge after = withFreshStatus(c);
                if (!after.getStatus().equals(c.getStatus())) changed++;
            } catch (RuntimeException e) {
                logger.warn("Could not advance status of challenge {}", c.getId(), e);
            }
        }
        return changed;
    }

    // --- helpers ---

    /**
     * Each participant's derived progress, reading only activity inside the challenge window and
     * reading participants in parallel. A storage failure for anyone fails the whole leaderboard.
     */
    private Map<String, Double> derivedProgressByParticipant(Challenge c) {
        Map<String, CompletableFuture<Double>> futures = new LinkedHashMap<>();
        for (String p : c.getParticipants()) {
            futures.put(p, CompletableFuture.supplyAsync(
                    () -> derivedProgress(c, activity.activities(p, c.getStartDate(), c.getEndDate())),
                    activityReads));
        }
        Map<String, Double> out = new HashMap<>();
        try {
            futures.forEach((p, f) -> out.put(p, f.join()));
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw e;
        }
        return out;
    }

    /** Ids Firestore can't address (blank, or containing '/') can't name a challenge. */
    private static void requireAddressable(String id) {
        if (id == null || id.isBlank() || id.contains("/")) throw notFound();
    }

    private Challenge requireVisible(String id, String uid, String inviteCode) {
        requireAddressable(id);
        Challenge c = repo.findById(id).orElseThrow(ChallengeService::notFound);
        String code = normalizeCode(inviteCode);
        boolean visible = !isCancelled(c)
                && (c.isParticipant(uid) || c.isPublic() || (code != null && code.equals(c.getInviteCode())));
        if (!visible) throw notFound();
        return withFreshStatus(c);
    }

    /** Persists upcoming→active→completed transitions so the app's realtime listener stays right. */
    private Challenge withFreshStatus(Challenge c) {
        Instant now = clock.instant();
        if (computeStatus(c, now).equals(c.getStatus())) return c;
        return repo.update(c.getId(), cur -> {
            String next = computeStatus(cur, now);
            if (next.equals(cur.getStatus())) return null;
            cur.setStatus(next);
            if (Challenge.STATUS_ACTIVE.equals(next)) cur.setLastUpdate("Challenge has started");
            if (Challenge.STATUS_COMPLETED.equals(next)) cur.setLastUpdate("Challenge has ended");
            return cur;
        }).orElse(c);
    }

    static String computeStatus(Challenge c, Instant now) {
        if (isCancelled(c)) return Challenge.STATUS_CANCELLED;
        if (now.isBefore(c.getStartDate())) return Challenge.STATUS_UPCOMING;
        if (now.isBefore(c.getEndDate())) return Challenge.STATUS_ACTIVE;
        return Challenge.STATUS_COMPLETED;
    }

    private static boolean isCancelled(Challenge c) {
        return Challenge.STATUS_CANCELLED.equals(c.getStatus());
    }

    private static int capacity(Challenge c) {
        Integer max = c.getMaxParticipants();
        return max != null ? Math.min(max, MAX_PARTICIPANTS) : MAX_PARTICIPANTS;
    }

    /** Sum of the activity that falls inside the challenge window. */
    static double derivedProgress(Challenge c, List<ChallengeActivitySource.Activity> activities) {
        double total = 0;
        for (ChallengeActivitySource.Activity a : activities) {
            if (a.at() == null || a.at().isBefore(c.getStartDate()) || !a.at().isBefore(c.getEndDate())) continue;
            total += TYPE_WORKOUTS.equals(c.getType()) ? 1 : a.distanceKm();
        }
        return total;
    }

    /**
     * Resolves the viewer's progress per challenge. Activity is read once, for the union of the
     * windows passed to {@link #cover} (re-read wider only if a challenge outside it comes up), and
     * self-reported progress reads just the viewer's own progress document.
     */
    private class ProgressLookup {
        private final String uid;
        private List<ChallengeActivitySource.Activity> activities;
        private Instant from;
        private Instant to;
        private final Map<String, Double> overrides = new HashMap<>();

        ProgressLookup(String uid) { this.uid = uid; }

        void override(String challengeId, double value) { overrides.put(challengeId, value); }

        /** Widens the activity window to include c's, when c's progress comes from activity. */
        void cover(Challenge c) {
            if (!DERIVED_TYPES.contains(c.getType())) return;
            if (from == null || c.getStartDate().isBefore(from)) from = c.getStartDate();
            if (to == null || c.getEndDate().isAfter(to)) to = c.getEndDate();
        }

        double progress(Challenge c) {
            if (overrides.containsKey(c.getId())) return overrides.get(c.getId());
            if (DERIVED_TYPES.contains(c.getType())) {
                if (activities == null || c.getStartDate().isBefore(from) || c.getEndDate().isAfter(to)) {
                    cover(c);
                    activities = activity.activities(uid, from, to);
                }
                return derivedProgress(c, activities);
            }
            return repo.findProgress(c.getId(), uid).orElse(0.0);
        }
    }

    private Map<String, Object> view(Challenge c, String uid, ProgressLookup progress) {
        boolean participating = c.isParticipant(uid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("title", c.getTitle());
        m.put("description", c.getDescription());
        m.put("type", c.getType());
        m.put("unit", UNITS.getOrDefault(c.getType(), ""));
        m.put("target", c.getTarget());
        m.put("duration", c.getDurationDays());
        m.put("startDate", iso(c.getStartDate()));
        m.put("endDate", iso(c.getEndDate()));
        m.put("status", c.getStatus());
        m.put("isPublic", c.isPublic());
        m.put("maxParticipants", c.getMaxParticipants());
        m.put("participantsCount", c.getParticipants().size());
        m.put("creatorId", c.getCreatorId());
        m.put("creatorName", c.getCreatorName());
        m.put("isCreator", uid != null && uid.equals(c.getCreatorId()));
        m.put("isParticipating", participating);
        m.put("progressSource", DERIVED_TYPES.contains(c.getType()) ? "activity" : "self_reported");
        if (participating) {
            double p = progress.progress(c);
            m.put("userProgress", round2(p));
            m.put("isCompleted", p >= c.getTarget());
            if (!c.isPublic()) m.put("inviteCode", c.getInviteCode());
        } else {
            m.put("userProgress", null);
            m.put("isCompleted", false);
        }
        m.put("createdAt", iso(c.getCreatedAt()));
        return m;
    }

    private static String memberName(Challenge c, String uid) {
        Challenge.Member m = c.getMembers().get(uid);
        return m != null && m.getName() != null ? m.getName() : "A participant";
    }

    private static Instant joinedAt(Challenge c, String uid) {
        Challenge.Member m = c.getMembers().get(uid);
        return m != null ? m.getJoinedAt() : null;
    }

    private String newInviteCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private static String normalizeCode(String code) {
        if (code == null || code.isBlank()) return null;
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static Instant parseDate(String s) {
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next format
        }
        try {
            return Instant.parse(s);
        } catch (DateTimeParseException ignored) {
            // try the next format
        }
        try {
            return LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** A whole number from a JSON number or numeric string; null for anything else (e.g. 2.5, "ten"). */
    static Long wholeNumber(Object o) {
        if (o == null || o instanceof Boolean) return null;
        try {
            BigDecimal d = new BigDecimal(o.toString().trim());
            return d.stripTrailingZeros().scale() <= 0 ? d.longValueExact() : null;
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    private static Double number(Object o) {
        if (o == null || o instanceof Boolean) return null;
        try {
            double d = Double.parseDouble(o.toString().trim());
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Boolean bool(Object o) {
        if (o instanceof Boolean b) return b;
        if (o != null && ("true".equalsIgnoreCase(o.toString().trim()) || "false".equalsIgnoreCase(o.toString().trim()))) {
            return Boolean.parseBoolean(o.toString().trim());
        }
        return null;
    }

    private static String trimmed(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static int percent(double progress, int target) {
        if (target <= 0) return 0;
        return (int) Math.min(100, Math.floor(progress * 100.0 / target));
    }

    private static String iso(Instant i) {
        return i != null ? i.toString() : null;
    }

    private static ChallengeException bad(String code, String message) {
        return new ChallengeException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static ChallengeException notFound() {
        return new ChallengeException(HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND", "Challenge not found");
    }
}

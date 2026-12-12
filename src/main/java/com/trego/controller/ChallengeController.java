package com.trego.controller;

import com.trego.model.User;
import com.trego.security.FirebaseUserPrincipal;
import com.trego.service.ChallengeException;
import com.trego.service.ChallengeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Challenge endpoints at {@code /social/challenges} (→ {@code /api/social/challenges}). Like the
 * other social endpoints, responses use flat top-level keys ({@code success}, {@code challenge} /
 * {@code challenges} / {@code leaderboard}) because the Flutter {@code SocialService} reads them
 * straight off {@code response.data}. Errors are {@code {success:false, message, code}}.
 */
@RestController
@RequestMapping("/social/challenges")
public class ChallengeController {

    private static final Logger logger = LoggerFactory.getLogger(ChallengeController.class);

    private final ChallengeService service;

    public ChallengeController(ChallengeService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(
            @RequestBody(required = false) Map<String, Object> req,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        Map<String, Object> challenge = service.create(
                principal.getFirebaseUid(), displayName(principal), req != null ? req : Map.of());
        return ResponseEntity.ok(ok("challenge", challenge));
    }

    /**
     * Without {@code isPublic} the joinable public challenges are included, because the app's
     * ChallengesScreen calls this with no parameter and builds its "Available" tab from the public
     * ones the user isn't in. {@code isPublic=false} returns only the caller's own challenges.
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(required = false) Boolean isPublic,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        List<Map<String, Object>> challenges =
                service.list(principal.getFirebaseUid(), isPublic == null || isPublic);
        return ResponseEntity.ok(ok("challenges", challenges));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(
            @PathVariable String id,
            @RequestParam(required = false) String code,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        return ResponseEntity.ok(ok("challenge", service.get(principal.getFirebaseUid(), id, code)));
    }

    @PostMapping("/{id}/join")
    public ResponseEntity<Map<String, Object>> join(
            @PathVariable String id,
            @RequestParam(required = false) String code,
            @RequestBody(required = false) Map<String, Object> req,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        String inviteCode = code;
        if (inviteCode == null && req != null && req.get("inviteCode") != null) {
            inviteCode = req.get("inviteCode").toString();
        }
        Map<String, Object> challenge =
                service.join(principal.getFirebaseUid(), displayName(principal), id, inviteCode);
        return ResponseEntity.ok(ok("challenge", challenge));
    }

    @PostMapping("/{id}/leave")
    public ResponseEntity<Map<String, Object>> leave(
            @PathVariable String id,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        return ResponseEntity.ok(ok("left", service.leave(principal.getFirebaseUid(), id)));
    }

    @GetMapping("/{id}/leaderboard")
    public ResponseEntity<Map<String, Object>> leaderboard(
            @PathVariable String id,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        Map<String, Object> body = ok(null, null);
        body.putAll(service.leaderboard(principal.getFirebaseUid(), id));
        return ResponseEntity.ok(body);
    }

    @PostMapping("/{id}/progress")
    public ResponseEntity<Map<String, Object>> progress(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, Object> req,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (unauthenticated(principal)) return unauthorized();
        Object value = req != null ? req.get("value") : null;
        return ResponseEntity.ok(ok("challenge", service.reportProgress(principal.getFirebaseUid(), id, value)));
    }

    // --- errors ---

    @ExceptionHandler(ChallengeException.class)
    public ResponseEntity<Map<String, Object>> handle(ChallengeException e) {
        return error(e.getStatus(), e.getCode(), e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request body is not valid JSON");
    }

    /** The Firestore repositories wrap storage failures in IllegalStateException. */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> storage(IllegalStateException e) {
        logger.error("Challenge storage failure", e);
        return error(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE", "Storage is unavailable, try again");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception e) {
        if (e instanceof ErrorResponse framework) {
            // Spring MVC errors (unsupported media type, bad parameter...) keep their own status.
            return error(framework.getStatusCode(), "INVALID_REQUEST", "Request could not be processed");
        }
        logger.error("Unexpected challenge error", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "SERVER_ERROR", "Something went wrong");
    }

    // --- helpers ---

    private static boolean unauthenticated(FirebaseUserPrincipal principal) {
        return principal == null || principal.getUser() == null;
    }

    /**
     * Name shown to other participants: full name, then username. Never the email, because public
     * challenges show participant names to people who aren't the user's friends.
     */
    static String displayName(FirebaseUserPrincipal principal) {
        User user = principal.getUser();
        StringBuilder full = new StringBuilder();
        for (String part : new String[] {user.getFirstName(), user.getLastName()}) {
            if (part != null && !part.isBlank()) {
                if (full.length() > 0) full.append(' ');
                full.append(part.trim());
            }
        }
        if (full.length() > 0) return full.toString();
        if (user.getUsername() != null && !user.getUsername().isBlank()) return user.getUsername().trim();
        return "Trego athlete";
    }

    private static Map<String, Object> ok(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        if (key != null) m.put(key, value);
        return m;
    }

    private static ResponseEntity<Map<String, Object>> unauthorized() {
        return error(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Authentication required");
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatusCode status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        body.put("code", code);
        return ResponseEntity.status(status).body(body);
    }
}

package com.trego.controller;

import com.trego.dto.ApiResponse;
import com.trego.security.FirebaseUserPrincipal;
import com.trego.security.PremiumRequired;
import com.trego.service.OpenAIService.CoachUnavailableException;
import com.trego.service.AICoachService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/ai-coach")
@PremiumRequired
public class AICoachController {

    /** Longest message /ask accepts; each message is sent to the AI model and costs per token. */
    static final int MAX_ASK_LENGTH = 1000;

    
    private static final Logger logger = LoggerFactory.getLogger(AICoachController.class);
    
    @Autowired
    private AICoachService aiCoachService;
    
    @GetMapping("/recommendations")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getPersonalizedRecommendations(@AuthenticationPrincipal FirebaseUserPrincipal principal) {
        try {
            logger.info("AI coach recommendations request from user: {}", principal.getFirebaseUid());
            
            Map<String, Object> recommendations = aiCoachService.getPersonalizedRecommendations(principal.getFirebaseUid());
            
            return ResponseEntity.ok(ApiResponse.success("AI coach recommendations retrieved successfully", recommendations));
            
        } catch (IllegalArgumentException e) {
            logger.warn("AI coach recommendations access denied for user {}: {}", principal.getFirebaseUid(), e.getMessage());
            return ResponseEntity.status(403)
                    .body(ApiResponse.error(e.getMessage(), "ACCESS_DENIED"));
        } catch (Exception e) {
            logger.error("AI coach recommendations failed for user {}: {}", principal.getFirebaseUid(), e.getMessage());
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Failed to get AI coach recommendations", "AI_COACH_REC_001"));
        }
    }
    
    @GetMapping("/progress-analysis")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProgressAnalysis(@AuthenticationPrincipal FirebaseUserPrincipal principal) {
        try {
            logger.info("Progress analysis request from user: {}", principal.getFirebaseUid());
            
            Map<String, Object> analysis = aiCoachService.getProgressAnalysis(principal.getFirebaseUid());
            
            return ResponseEntity.ok(ApiResponse.success("Progress analysis completed successfully", analysis));
            
        } catch (Exception e) {
            logger.error("Progress analysis failed for user {}: {}", principal.getFirebaseUid(), e.getMessage());
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Failed to analyze progress", "PROGRESS_ANALYSIS_001"));
        }
    }
    
    @PostMapping("/ask")
    public ResponseEntity<ApiResponse<String>> chatWithAICoach(
            @RequestBody(required = false) Map<String, Object> request,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        
        Object raw = request == null ? null : request.get("message");
        String message = raw instanceof String str ? str.trim() : null;
        if (message == null || message.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Type a message for your coach", "VAL_001"));
        }
        if (message.length() > MAX_ASK_LENGTH) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Keep your message to " + MAX_ASK_LENGTH + " characters or fewer", "VAL_008"));
        }

        try {
            logger.info("AI coach chat request from user: {}", principal.getFirebaseUid());
            
            String response = aiCoachService.chatWithAICoach(principal.getFirebaseUid(), message);
            
            return ResponseEntity.ok(ApiResponse.success("AI coach response generated", response));
            
        } catch (CoachUnavailableException e) {
            logger.warn("AI coach chat unavailable for user {}: {}", principal.getFirebaseUid(), e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header(HttpHeaders.RETRY_AFTER, "30")
                    .body(ApiResponse.error("Your coach couldn't answer just now. Please try again.", "AI_COACH_CHAT_002"));
        } catch (IllegalArgumentException e) {
            logger.warn("AI coach chat access denied for user {}: {}", principal.getFirebaseUid(), e.getMessage());
            return ResponseEntity.status(403)
                    .body(ApiResponse.error(e.getMessage(), "ACCESS_DENIED"));
        } catch (Exception e) {
            logger.error("AI coach chat failed for user {}: {}", principal.getFirebaseUid(), e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error("Failed to get AI coach response", "AI_COACH_CHAT_001"));
        }
    }

    /** Empty, malformed or non-object JSON bodies get the same ApiResponse error as a missing message. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<String>> unreadableBody(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.error("Type a message for your coach", "VAL_001"));
    }
}

package com.trego.controller;

import com.google.firebase.auth.FirebaseAuthException;
import com.trego.dto.*;
import com.trego.security.FirebaseUserPrincipal;
import com.trego.service.AuthService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/auth")
public class AuthController {
    
    private static final Logger logger = LoggerFactory.getLogger(AuthController.class);

    static final String LIVE_BILLING_MESSAGE = "Cancel your subscription, and finish or abandon any checkout you started, "
            + "before deleting your account. An abandoned checkout stops blocking deletion 24 hours after it was started.";
    
    @Autowired
    private AuthService authService;
    
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest request) {
        try {
            logger.info("Registration request received for email: {}", request.getEmail());
            
            AuthResponse authResponse = authService.registerUser(request);
            
            ApiResponse<AuthResponse> response = ApiResponse.success(
                "User registered successfully. Please check your email for verification.",
                authResponse
            );
            
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
            
        } catch (IllegalArgumentException e) {
            logger.warn("Registration failed - validation error: {}", e.getMessage());
            return ResponseEntity.badRequest()
                .body(ApiResponse.error(e.getMessage(), "VAL_001"));

        } catch (IllegalStateException e) {
            logger.error("Registration unavailable: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error("Sign-up is temporarily unavailable", "AUTH_008"));
                
        } catch (Exception e) {
            logger.error("Registration failed - unexpected error: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Registration failed. Please try again.", "REG_001"));
        }
    }
    
    /**
     * Exchange a Firebase ID token for Trego tokens. Passwords are checked by Firebase on the
     * device, never here: a request with only email and password is refused.
     */
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody AuthRequest request) {
        if (request.getIdToken() == null || request.getIdToken().isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("Sign in with Firebase and send its idToken", "AUTH_007"));
        }
        try {
            AuthResponse authResponse = authService.loginWithFirebaseToken(request.getIdToken());
            return ResponseEntity.ok(ApiResponse.success("Login successful", authResponse));

        } catch (FirebaseAuthException | IllegalArgumentException e) {
            logger.warn("Login failed: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("Invalid credentials", "AUTH_001"));

        } catch (IllegalStateException e) {
            logger.error("Login unavailable: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error("Sign-in is temporarily unavailable", "AUTH_008"));

        } catch (Exception e) {
            logger.error("Login failed - unexpected error: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Login failed. Please try again.", "AUTH_002"));
        }
    }
    
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<Map<String, Object>>> refresh(@RequestBody Map<String, String> request) {
        try {
            String refreshToken = request.get("refreshToken");
            if (refreshToken == null || refreshToken.isEmpty()) {
                return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Refresh token is required", "VAL_002"));
            }
            
            logger.info("Token refresh request received");
            
            String newAccessToken = authService.refreshToken(refreshToken);
            
            Map<String, Object> tokenData = Map.of(
                "accessToken", newAccessToken,
                "expiresIn", 86400000L // 24 hours
            );
            
            ApiResponse<Map<String, Object>> response = ApiResponse.success("Token refreshed successfully", tokenData);
            return ResponseEntity.ok(response);
            
        } catch (IllegalArgumentException e) {
            logger.warn("Token refresh failed: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("Invalid refresh token", "AUTH_004"));

        } catch (IllegalStateException e) {
            logger.error("Token refresh unavailable: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error("Sign-in is temporarily unavailable", "AUTH_008"));
                
        } catch (Exception e) {
            logger.error("Token refresh failed - unexpected error: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Token refresh failed. Please try again.", "AUTH_005"));
        }
    }
    
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AuthResponse>> getCurrentUser(@AuthenticationPrincipal FirebaseUserPrincipal principal) {
        try {
            if (principal == null || principal.getUser() == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required", "AUTH_003"));
            }
            
            String userId = principal.getUser().getId();
            logger.info("Get current user request for: {}", userId);
            
            AuthResponse userResponse = authService.getCurrentUser(userId);
            
            ApiResponse<AuthResponse> response = ApiResponse.success("User information retrieved successfully", userResponse);
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            logger.error("Get current user failed: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Failed to retrieve user information", "USER_001"));
        }
    }
    
    @PutMapping("/profile")
    public ResponseEntity<ApiResponse<AuthResponse>> updateProfile(
            @AuthenticationPrincipal FirebaseUserPrincipal principal,
            @Valid @RequestBody ProfileUpdateRequest request) {
        try {
            if (principal == null || principal.getUser() == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required", "AUTH_003"));
            }
            
            String userId = principal.getUser().getId();
            logger.info("Profile update request for user: {}", userId);
            
            AuthResponse userResponse = authService.updateUserProfile(userId, request);
            
            ApiResponse<AuthResponse> response = ApiResponse.success("Profile updated successfully", userResponse);
            return ResponseEntity.ok(response);
            
        } catch (IllegalArgumentException e) {
            logger.warn("Profile update failed - validation error: {}", e.getMessage());
            return ResponseEntity.badRequest()
                .body(ApiResponse.error(e.getMessage(), "VAL_003"));
                
        } catch (Exception e) {
            logger.error("Profile update failed: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Profile update failed. Please try again.", "PROFILE_001"));
        }
    }

    /** Claim or rename to a unique username. */
    @PutMapping("/username")
    public ResponseEntity<ApiResponse<AuthResponse>> setUsername(
            @AuthenticationPrincipal FirebaseUserPrincipal principal,
            @RequestBody Map<String, String> request) {
        try {
            if (principal == null || principal.getUser() == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required", "AUTH_003"));
            }
            String userId = principal.getUser().getId();
            AuthResponse userResponse = authService.setUsername(userId, request.get("username"));
            return ResponseEntity.ok(ApiResponse.success("Username updated", userResponse));

        } catch (IllegalArgumentException e) {
            // Invalid or reserved format.
            return ResponseEntity.badRequest()
                .body(ApiResponse.error(e.getMessage(), "USERNAME_INVALID"));

        } catch (IllegalStateException e) {
            // Taken by another user.
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.error(e.getMessage(), "USERNAME_TAKEN"));

        } catch (Exception e) {
            logger.error("Username update failed: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Username update failed. Please try again.", "USERNAME_001"));
        }
    }

    /*
     * Email verification and password reset are done by Firebase in the app
     * (sendEmailVerification / sendPasswordResetEmail). These endpoints used to report
     * success without doing anything; they now say so honestly.
     */
    @PostMapping({"/verify-email", "/forgot-password", "/reset-password"})
    public ResponseEntity<ApiResponse<Map<String, Object>>> handledByFirebase() {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
            .body(ApiResponse.error("This is handled by Firebase in the app", "AUTH_USE_FIREBASE"));
    }
    
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Map<String, Object>>> logout(
            @AuthenticationPrincipal FirebaseUserPrincipal principal,
            @RequestBody(required = false) Map<String, String> request) {
        try {
            if (principal == null || principal.getUser() == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required", "AUTH_003"));
            }
            
            String userId = principal.getUser().getId();
            logger.info("Logout request for user: {}", userId);
            
            // Trego tokens are stateless: signing out means the app discards its tokens and signs
            // out of Firebase on this device. Nothing is revoked server-side, and other devices
            // stay signed in.
            Map<String, Object> result = Map.of(
                "loggedOut", true,
                "tokensRevoked", false,
                "loggedOutAt", java.time.LocalDateTime.now()
            );
            
            ApiResponse<Map<String, Object>> response = ApiResponse.success("Signed out on this device", result);
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            logger.error("Logout failed: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Logout failed. Please try again.", "LOGOUT_001"));
        }
    }
    
    @DeleteMapping("/account")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteAccount(
            @AuthenticationPrincipal FirebaseUserPrincipal principal,
            @RequestBody(required = false) Map<String, String> request) {
        try {
            if (principal == null || principal.getUser() == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required", "AUTH_003"));
            }
            
            boolean confirmDeletion = request != null && Boolean.parseBoolean(request.get("confirmDeletion"));
            if (!confirmDeletion) {
                return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Account deletion must be confirmed", "VAL_007"));
            }

            String userId = principal.getUser().getId();

            // Until deletion also cancels Stripe, refuse while a paid subscription is attached or a
            // checkout could still create one, so nobody is charged for an account that no longer exists.
            if (authService.hasPaidPlan(userId)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.error(LIVE_BILLING_MESSAGE, "DELETE_002"));
            }
            
            logger.info("Account deletion request for user: {}", userId);
            
            authService.deleteUser(userId);
            
            Map<String, Object> result = Map.of(
                "deletedAt", java.time.LocalDateTime.now(),
                "accountDeleted", true
            );
            
            ApiResponse<Map<String, Object>> response = ApiResponse.success("Account deleted successfully", result);
            return ResponseEntity.ok(response);
            
        } catch (com.trego.service.AccountDeletionService.LiveBillingException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.error(LIVE_BILLING_MESSAGE, "DELETE_002"));
        } catch (Exception e) {
            logger.error("Account deletion failed: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Account deletion failed. Please try again.", "DELETE_001"));
        }
    }
}
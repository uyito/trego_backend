package com.trego.controller;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import com.trego.config.SecurityConfig;
import com.trego.dto.AuthResponse;
import com.trego.model.User;
import com.trego.security.FirebaseAuthenticationFilter;
import com.trego.security.JwtAuthenticationEntryPoint;
import com.trego.security.JwtUtil;
import com.trego.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs /auth requests through the REAL FirebaseAuthenticationFilter and SecurityConfig
 * (other controller tests replace the filter with a pass-through, which hid two bugs:
 * password-free login and every signed-in /auth endpoint returning 401).
 */
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, FirebaseAuthenticationFilter.class, JwtAuthenticationEntryPoint.class})
@TestPropertySource(properties = "cors.allowed-origins=http://localhost:3000")
class AuthSecurityFlowTest {

    private static final String GOOD_ID_TOKEN = "firebase-id-token-alice";

    @Autowired MockMvc mvc;

    @MockBean AuthService authService;
    @MockBean FirebaseAuth firebaseAuth;
    @MockBean JwtUtil jwtUtil;

    private User alice;

    @BeforeEach
    void setUp() throws Exception {
        alice = new User();
        alice.setId("alice");
        alice.setEmail("alice@test.example");
        alice.setActive(true);
        alice.setRoles(new java.util.ArrayList<>(List.of("USER")));

        // Not a Trego JWT, so the filter falls through to Firebase verification.
        when(jwtUtil.isAccessToken(anyString())).thenReturn(false);
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn("alice");
        when(firebaseAuth.verifyIdToken(GOOD_ID_TOKEN)).thenReturn(token);
        when(authService.findUserById("alice")).thenReturn(Optional.of(alice));
    }

    @Test
    void loginWithEmailAndPasswordOnlyIsRefused() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@test.example\",\"password\":\"anything-at-all\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_007"));
        verify(authService, never()).loginWithFirebaseToken(anyString());
    }

    @Test
    void loginWithFirebaseIdTokenIssuesTokens() throws Exception {
        AuthResponse response = AuthResponse.fromUserWithTokens(alice, "access-1", "refresh-1", 86400000L);
        when(authService.loginWithFirebaseToken(GOOD_ID_TOKEN)).thenReturn(response);

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + GOOD_ID_TOKEN + "\",\"provider\":\"firebase\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("access-1"))
                .andExpect(jsonPath("$.data.userId").value("alice"));
    }

    @Test
    void loginWithBadIdTokenIsUnauthorized() throws Exception {
        when(authService.loginWithFirebaseToken("forged"))
                .thenThrow(mock(com.google.firebase.auth.FirebaseAuthException.class));
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"forged\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_001"));
    }

    @Test
    void loginWhenJwtSigningIsDisabledIsServiceUnavailable() throws Exception {
        when(authService.loginWithFirebaseToken(GOOD_ID_TOKEN)).thenThrow(new IllegalStateException("no secret"));
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + GOOD_ID_TOKEN + "\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void signedInUsernameChangeReachesTheController() throws Exception {
        when(authService.setUsername(eq("alice"), eq("alice_runs"))).thenReturn(AuthResponse.fromUser(alice));
        mvc.perform(put("/auth/username").header("Authorization", "Bearer " + GOOD_ID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"alice_runs\"}"))
                .andExpect(status().isOk());
        verify(authService).setUsername("alice", "alice_runs");
    }

    @Test
    void signedInMeReachesTheController() throws Exception {
        when(authService.getCurrentUser("alice")).thenReturn(AuthResponse.fromUser(alice));
        mvc.perform(get("/auth/me").header("Authorization", "Bearer " + GOOD_ID_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("alice"));
    }

    @Test
    void usernameWithoutTokenIsUnauthorized() throws Exception {
        mvc.perform(put("/auth/username").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice_runs\"}"))
                .andExpect(status().isUnauthorized());
        verify(authService, never()).setUsername(anyString(), anyString());
    }

    @Test
    void meWithInvalidTokenIsUnauthorized() throws Exception {
        when(firebaseAuth.verifyIdToken("garbage")).thenThrow(new IllegalArgumentException("not a token"));
        mvc.perform(get("/auth/me").header("Authorization", "Bearer garbage"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordResetStubNoLongerClaimsSuccess() throws Exception {
        for (String path : List.of("/auth/forgot-password", "/auth/reset-password", "/auth/verify-email")) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"alice@test.example\",\"verificationCode\":\"1\"}"))
                    .andExpect(status().isNotImplemented())
                    .andExpect(jsonPath("$.success").value(false));
        }
    }

    @Test
    void deleteAccountIsRefusedWhileAPaidPlanIsAttached() throws Exception {
        when(authService.hasPaidPlan("alice")).thenReturn(true);
        mvc.perform(delete("/auth/account").header("Authorization", "Bearer " + GOOD_ID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmDeletion\":\"true\"}"))
                .andExpect(status().isConflict());
        verify(authService, never()).deleteUser(any());
    }

    @Test
    void deleteAccountRefusedMidRequestByLiveBillingIsAConflict() throws Exception {
        when(authService.hasPaidPlan("alice")).thenReturn(false);
        doThrow(new com.trego.service.AccountDeletionService.LiveBillingException("checkout opened meanwhile"))
                .when(authService).deleteUser("alice");
        mvc.perform(delete("/auth/account").header("Authorization", "Bearer " + GOOD_ID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmDeletion\":\"true\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("DELETE_002"));
    }

    @Test
    void deleteAccountNeedsConfirmation() throws Exception {
        mvc.perform(delete("/auth/account").header("Authorization", "Bearer " + GOOD_ID_TOKEN))
                .andExpect(status().isBadRequest());
        verify(authService, never()).deleteUser(any());
    }

    @Test
    void deleteAccountWithoutPaidPlanDeletes() throws Exception {
        when(authService.hasPaidPlan("alice")).thenReturn(false);
        mvc.perform(delete("/auth/account").header("Authorization", "Bearer " + GOOD_ID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmDeletion\":\"true\"}"))
                .andExpect(status().isOk());
        verify(authService).deleteUser("alice");
    }

    @Test
    void deleteAccountFailurePartwayIsAnError() throws Exception {
        when(authService.hasPaidPlan("alice")).thenReturn(false);
        doThrow(new java.util.concurrent.ExecutionException("firestore down", null))
                .when(authService).deleteUser("alice");
        mvc.perform(delete("/auth/account").header("Authorization", "Bearer " + GOOD_ID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmDeletion\":\"true\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("DELETE_001"));
    }

    @Test
    void logoutIsHonestAboutWhatItDoes() throws Exception {
        mvc.perform(post("/auth/logout").header("Authorization", "Bearer " + GOOD_ID_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tokensRevoked").value(false));
    }

    @Test
    void refreshWhenJwtSigningIsDisabledIsServiceUnavailable() throws Exception {
        when(authService.refreshToken("r")).thenThrow(new IllegalStateException("no secret"));
        mvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"r\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void registerWhenJwtSigningIsDisabledIsServiceUnavailable() throws Exception {
        when(authService.registerUser(any())).thenThrow(new IllegalStateException("no secret"));
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@test.example\",\"password\":\"Password123!\",\"firstName\":\"New\",\"lastName\":\"User\"}"))
                .andExpect(status().isServiceUnavailable());
    }
}

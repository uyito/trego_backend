package com.trego.controller;

import com.trego.config.SecurityConfig;
import com.trego.service.ChallengeException;
import com.trego.service.ChallengeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ChallengeController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "cors.allowed-origins=http://localhost:3000")
class ChallengeControllerTest extends SecuredControllerTestBase {

    @Autowired MockMvc mvc;

    @MockBean ChallengeService service;

    private static final Map<String, Object> CHALLENGE = Map.of("id", "c1", "title", "Ten workouts");

    @Test
    void everyEndpointRequiresAuth() throws Exception {
        List<MockHttpServletRequestBuilder> calls = List.of(
                post("/social/challenges").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"),
                get("/social/challenges"),
                get("/social/challenges/c1"),
                post("/social/challenges/c1/join").with(csrf()),
                post("/social/challenges/c1/leave").with(csrf()),
                get("/social/challenges/c1/leaderboard"),
                post("/social/challenges/c1/progress").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":1}"));
        for (MockHttpServletRequestBuilder call : calls) {
            mvc.perform(call).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(service);
    }

    @Test
    void createReturnsFlatChallengeKey() throws Exception {
        when(service.create(eq("alice"), anyString(), anyMap())).thenReturn(CHALLENGE);

        mvc.perform(post("/social/challenges").with(csrf()).with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Ten workouts\",\"description\":\"\",\"type\":\"workouts\","
                                + "\"target\":10,\"duration\":30,\"isPublic\":true,\"maxParticipants\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.challenge.id").value("c1"))
                .andExpect(jsonPath("$.data").doesNotExist());
        // The test user has no name or username, so the email must not leak as the display name.
        verify(service).create(eq("alice"), eq("Trego athlete"), anyMap());
    }

    @Test
    void createValidationErrorCarriesCode() throws Exception {
        when(service.create(eq("alice"), anyString(), anyMap()))
                .thenThrow(new ChallengeException(HttpStatus.BAD_REQUEST, "INVALID_TYPE", "Type must be ..."));

        mvc.perform(post("/social/challenges").with(csrf()).with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"swimming\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INVALID_TYPE"))
                .andExpect(jsonPath("$.message").value("Type must be ..."));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/social/challenges").with(csrf()).with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void listWithoutIsPublicIncludesPublicLikeTheAppExpects() throws Exception {
        // ChallengesScreen calls getChallenges() with no isPublic and fills "Available" from it.
        when(service.list("alice", true)).thenReturn(List.of(CHALLENGE));

        mvc.perform(get("/social/challenges").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.challenges[0].id").value("c1"));
        verify(service).list("alice", true);
    }

    @Test
    void listWithIsPublicFalseIsOwnChallengesOnly() throws Exception {
        when(service.list("alice", false)).thenReturn(List.of(CHALLENGE));

        mvc.perform(get("/social/challenges").param("isPublic", "false").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].id").value("c1"));
        verify(service).list("alice", false);
    }

    @Test
    void listIncludesPublicWhenAsked() throws Exception {
        when(service.list("alice", true)).thenReturn(List.of());

        mvc.perform(get("/social/challenges").param("isPublic", "true").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges").isArray());
        verify(service).list("alice", true);
    }

    @Test
    void getHiddenChallengeIs404() throws Exception {
        when(service.get("bob", "c1", null)).thenThrow(
                new ChallengeException(HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND", "Challenge not found"));

        mvc.perform(get("/social/challenges/c1").with(authenticatedAs("bob")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
    }

    @Test
    void joinWithoutBodyLikeTheApp() throws Exception {
        when(service.join(eq("bob"), anyString(), eq("c1"), isNull())).thenReturn(CHALLENGE);

        mvc.perform(post("/social/challenges/c1/join").with(csrf()).with(authenticatedAs("bob")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.challenge.id").value("c1"));
    }

    @Test
    void joinPassesInviteCodeFromBodyOrQuery() throws Exception {
        when(service.join(eq("bob"), anyString(), eq("c1"), eq("ABCD2345"))).thenReturn(CHALLENGE);

        mvc.perform(post("/social/challenges/c1/join").with(csrf()).with(authenticatedAs("bob"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"inviteCode\":\"ABCD2345\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/social/challenges/c1/join").param("code", "ABCD2345")
                        .with(csrf()).with(authenticatedAs("bob")))
                .andExpect(status().isOk());
    }

    @Test
    void joinEndedChallengeIs409() throws Exception {
        when(service.join(eq("bob"), anyString(), eq("c1"), any())).thenThrow(
                new ChallengeException(HttpStatus.CONFLICT, "CHALLENGE_ENDED", "This challenge has ended"));

        mvc.perform(post("/social/challenges/c1/join").with(csrf()).with(authenticatedAs("bob")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("CHALLENGE_ENDED"));
    }

    @Test
    void leaveReportsWhetherAnythingChanged() throws Exception {
        when(service.leave("bob", "c1")).thenReturn(false);

        mvc.perform(post("/social/challenges/c1/leave").with(csrf()).with(authenticatedAs("bob")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.left").value(false));
    }

    @Test
    void leaderboardIsFlat() throws Exception {
        when(service.leaderboard("alice", "c1")).thenReturn(Map.of(
                "challenge", CHALLENGE,
                "leaderboard", List.of(Map.of("rank", 1, "userId", "alice", "progress", 3.0))));

        mvc.perform(get("/social/challenges/c1/leaderboard").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.challenge.id").value("c1"))
                .andExpect(jsonPath("$.leaderboard[0].rank").value(1));
    }

    @Test
    void leaderboardForNonParticipantIs403() throws Exception {
        when(service.leaderboard("bob", "c1")).thenThrow(
                new ChallengeException(HttpStatus.FORBIDDEN, "NOT_A_PARTICIPANT", "Join the challenge"));

        mvc.perform(get("/social/challenges/c1/leaderboard").with(authenticatedAs("bob")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_A_PARTICIPANT"));
    }

    @Test
    void progressPassesValue() throws Exception {
        when(service.reportProgress("alice", "c1", 1200)).thenReturn(CHALLENGE);

        mvc.perform(post("/social/challenges/c1/progress").with(csrf()).with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":1200}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge.id").value("c1"));
    }

    @Test
    void storageFailureIs503() throws Exception {
        when(service.list(eq("alice"), anyBoolean())).thenThrow(new IllegalStateException("read failed"));

        mvc.perform(get("/social/challenges").with(authenticatedAs("alice")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("STORAGE_UNAVAILABLE"));
    }
}

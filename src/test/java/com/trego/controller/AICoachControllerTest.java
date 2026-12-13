package com.trego.controller;

import com.trego.config.SecurityConfig;
import com.trego.service.AICoachService;
import com.trego.service.PremiumAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The premium gate on /ai-coach/**. */
@WebMvcTest(AICoachController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "cors.allowed-origins=http://localhost:3000")
class AICoachControllerTest extends SecuredControllerTestBase {

    @Autowired MockMvc mvc;
    @MockBean AICoachService aiCoachService;
    @MockBean PremiumAccessService premiumAccessService;

    @Test
    void unauthenticatedIs401() throws Exception {
        mvc.perform(get("/ai-coach/recommendations")).andExpect(status().isUnauthorized());
        verifyNoInteractions(aiCoachService);
    }

    @Test
    void freeUserGetsPremiumRequired() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(false);
        mvc.perform(get("/ai-coach/recommendations").with(authenticatedAs("alice")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("PREMIUM_REQUIRED"));
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(aiCoachService);
    }

    @Test
    void premiumUserReachesCoachWithTheirUid() throws Exception {
        when(premiumAccessService.hasPremium(argThat(u -> "alice".equals(u.getId())))).thenReturn(true);
        when(aiCoachService.getPersonalizedRecommendations(eq("alice"))).thenReturn(Map.of("tip", "rest day"));
        mvc.perform(get("/ai-coach/recommendations").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tip").value("rest day"));
    }

    @Test
    void askRejectsMissingBlankAndOverlongMessages() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(true);
        for (String body : new String[] {"{}", "{\"message\":\"   \"}", "{\"message\":42}", "", "null", "[]", "{not json"}) {
            mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VAL_001"));
        }
        String tooLong = "a".repeat(AICoachController.MAX_ASK_LENGTH + 1);
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VAL_008"));
        verifyNoInteractions(aiCoachService);
    }

    @Test
    void askPassesTrimmedMessageAtTheLimit() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(true);
        String atLimit = "b".repeat(AICoachController.MAX_ASK_LENGTH);
        when(aiCoachService.chatWithAICoach(eq("alice"), eq(atLimit))).thenReturn("ok");
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"  " + atLimit + "  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("ok"));
    }

    @Test
    void premiumGateRunsBeforeValidation() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(false);
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("PREMIUM_REQUIRED"));
        verifyNoInteractions(aiCoachService);
    }

    @Test
    void askReturns503WhenTheModelFails() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(true);
        when(aiCoachService.chatWithAICoach(eq("alice"), eq("hi")))
                .thenThrow(new com.trego.service.OpenAIService.CoachUnavailableException("down", new RuntimeException()));
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("AI_COACH_CHAT_002"));
    }

    @Test
    void askReturns500OnAnyOtherServerFault() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(true);
        when(aiCoachService.chatWithAICoach(eq("alice"), eq("hi")))
                .thenThrow(new java.util.concurrent.ExecutionException("firestore", new RuntimeException()));
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("AI_COACH_CHAT_001"));
    }

    @Test
    void askReturns500WhenTheModelIsNotConfigured() throws Exception {
        when(premiumAccessService.hasPremium(any())).thenReturn(true);
        when(aiCoachService.chatWithAICoach(eq("alice"), eq("hi")))
                .thenThrow(new IllegalStateException("OpenAI API key is not configured"));
        mvc.perform(post("/ai-coach/ask").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("AI_COACH_CHAT_001"));
    }
}

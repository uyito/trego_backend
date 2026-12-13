package com.trego.service;

import com.theokanning.openai.service.OpenAiService;
import com.trego.model.UserProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenAIServiceTest {

    @Test
    void coachChatFailureIsAnErrorNotACannedAnswer() {
        // No API key configured, so the model call fails before any network use.
        OpenAIService service = new OpenAIService();
        assertThatThrownBy(() -> service.generateCoachResponse(new UserProfile("alice"), "hi", Map.of()))
                .isInstanceOf(OpenAIService.CoachUnavailableException.class);
    }

    @Test
    void coachChatFailsCleanlyWhenTheModelCallThrows() {
        OpenAiService client = mock(OpenAiService.class);
        when(client.createChatCompletion(any())).thenThrow(new RuntimeException("timeout"));
        OpenAIService service = new OpenAIService() {
            @Override
            OpenAiService getOpenAiService() {
                return client;
            }
        };
        assertThatThrownBy(() -> service.generateCoachResponse(new UserProfile("alice"), "hi", Map.of()))
                .isInstanceOf(OpenAIService.CoachUnavailableException.class)
                .hasCauseInstanceOf(RuntimeException.class);
    }

    @Test
    void emptyProfileFieldsReadAsNotSet() {
        assertThat(OpenAIService.describe(null)).isEqualTo("not set");
        assertThat(OpenAIService.describe(List.of())).isEqualTo("not set");
        assertThat(OpenAIService.describe(" ")).isEqualTo("not set");
        assertThat(OpenAIService.describe(List.of("strength"))).isEqualTo("[strength]");
        assertThat(OpenAIService.describe("beginner")).isEqualTo("beginner");
    }

    @Test
    void modelTimeoutIsBelowTheProxyAndAppTimeouts() {
        assertThat(OpenAIService.MODEL_TIMEOUT.getSeconds()).isLessThan(60);
    }
}

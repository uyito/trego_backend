package com.trego.service;

import com.trego.model.UserProfile;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAIServiceTest {

    @Test
    void coachChatFailureIsAnErrorNotACannedAnswer() {
        // No API key configured, so the model call fails before any network use.
        OpenAIService service = new OpenAIService();
        assertThatThrownBy(() -> service.generateCoachResponse(new UserProfile("alice"), "hi", Map.of()))
                .isInstanceOf(OpenAIService.CoachUnavailableException.class);
    }
}

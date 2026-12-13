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
    void missingApiKeyIsASetupFaultNotARetryableOutage() {
        // No API key configured: the controller maps this to 500, not a 503 with Retry-After.
        OpenAIService service = new OpenAIService();
        assertThatThrownBy(() -> service.generateCoachResponse(new UserProfile("alice"), "hi", Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(OpenAIService.CoachUnavailableException.class);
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
    void theModelClientCapsTheWholeCall() throws Exception {
        OpenAIService service = new OpenAIService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "apiKey", "sk-test");
        OpenAiService client = service.getOpenAiService();
        // The OkHttp client sits behind the retrofit API; find it and check its limits.
        okhttp3.OkHttpClient http = findOkHttp(client);
        assertThat(http.callTimeoutMillis()).isEqualTo(OpenAIService.MODEL_TIMEOUT.toMillis());
        assertThat(OpenAIService.MODEL_TIMEOUT.getSeconds()).isLessThan(60);
    }

    private static okhttp3.OkHttpClient findOkHttp(OpenAiService client) throws Exception {
        Object api = org.springframework.test.util.ReflectionTestUtils.getField(client, "api");
        java.lang.reflect.InvocationHandler handler = java.lang.reflect.Proxy.getInvocationHandler(api);
        for (Class<?> c = handler.getClass(); c != null; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                f.setAccessible(true);
                Object v = f.get(handler);
                if (v instanceof retrofit2.Retrofit r) {
                    return (okhttp3.OkHttpClient) r.callFactory();
                }
            }
        }
        throw new AssertionError("no Retrofit behind the OpenAI API proxy");
    }
}

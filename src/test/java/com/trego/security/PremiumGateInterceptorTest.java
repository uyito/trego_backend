package com.trego.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trego.service.PremiumAccessService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** The gate fails closed even if a gated endpoint were reached without authentication. */
class PremiumGateInterceptorTest {

    @PremiumRequired
    static class Gated {
        public void handle() {
        }
    }

    static class Open {
        public void handle() {
        }
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @SuppressWarnings("unchecked")
    private final ObjectProvider<PremiumAccessService> provider = mock(ObjectProvider.class);
    private final PremiumGateInterceptor gate = new PremiumGateInterceptor(provider, new ObjectMapper().findAndRegisterModules());

    @Test
    void gatedEndpointWithoutPrincipalIs401InEnvelope() throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        boolean proceed = gate.preHandle(new MockHttpServletRequest(), res,
                new HandlerMethod(new Gated(), Gated.class.getMethod("handle")));
        assertThat(proceed).isFalse();
        assertThat(res.getStatus()).isEqualTo(401);
        assertThat(res.getContentAsString()).contains("\"success\":false").contains("AUTH_REQUIRED");
        verifyNoInteractions(provider);
    }

    @Test
    void ungatedEndpointPassesWithoutChecks() throws Exception {
        boolean proceed = gate.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(),
                new HandlerMethod(new Open(), Open.class.getMethod("handle")));
        assertThat(proceed).isTrue();
        verifyNoInteractions(provider);
    }
}

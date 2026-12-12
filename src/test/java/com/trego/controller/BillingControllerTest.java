package com.trego.controller;

import com.trego.config.SecurityConfig;
import com.trego.dto.billing.CheckoutSessionDto;
import com.trego.dto.billing.ClubSubscriptionDto;
import com.trego.dto.billing.PlanDto;
import com.trego.dto.billing.PortalSessionDto;
import com.trego.dto.billing.SubscriptionInfoDto;
import com.trego.dto.billing.SubscriptionStatusDto;
import com.trego.service.BillingException;
import com.trego.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BillingController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "cors.allowed-origins=http://localhost:3000")
class BillingControllerTest extends SecuredControllerTestBase {

    @Autowired MockMvc mvc;
    @MockBean SubscriptionService subscriptionService;

    @Test
    void allBillingEndpointsRequireAuth() throws Exception {
        mvc.perform(get("/billing/plans")).andExpect(status().isUnauthorized());
        mvc.perform(get("/billing/subscription")).andExpect(status().isUnauthorized());
        mvc.perform(post("/billing/checkout").contentType(MediaType.APPLICATION_JSON).content("{\"plan\":\"CLUB\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/billing/portal").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(subscriptionService);
    }

    @Test
    void plansReturnsCatalog() throws Exception {
        when(subscriptionService.listPlans()).thenReturn(List.of(
                new PlanDto("INDIVIDUAL_PREMIUM", "Trego Premium", 799, "usd", "month", "USER", true),
                new PlanDto("CLUB", "Trego Club", 9900, "usd", "month", "CLUB", true)));
        mvc.perform(get("/billing/plans").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].plan").value("INDIVIDUAL_PREMIUM"))
                .andExpect(jsonPath("$.data[0].unitAmountCents").value(799))
                .andExpect(jsonPath("$.data[1].unitAmountCents").value(9900));
    }

    @Test
    void checkoutReturnsSessionUrlForCaller() throws Exception {
        when(subscriptionService.startCheckout(argThat(u -> u != null && "alice".equals(u.getId())),
                eq("INDIVIDUAL_PREMIUM"), isNull()))
                .thenReturn(new CheckoutSessionDto("cs_test_1", "https://checkout.stripe.com/c/pay/cs_test_1"));
        mvc.perform(post("/billing/checkout").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"plan\":\"INDIVIDUAL_PREMIUM\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value("cs_test_1"))
                .andExpect(jsonPath("$.data.url").value("https://checkout.stripe.com/c/pay/cs_test_1"));
    }

    @Test
    void checkoutErrorsUseStandardEnvelope() throws Exception {
        when(subscriptionService.startCheckout(any(), eq("CLUB"), eq("club-1")))
                .thenThrow(new BillingException(HttpStatus.CONFLICT, "ALREADY_SUBSCRIBED", "already active"));
        mvc.perform(post("/billing/checkout").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"plan\":\"CLUB\",\"clubId\":\"club-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("ALREADY_SUBSCRIBED"));
    }

    @Test
    void checkoutWithEmptyBodyReachesValidation() throws Exception {
        when(subscriptionService.startCheckout(any(), isNull(), isNull()))
                .thenThrow(new BillingException(HttpStatus.BAD_REQUEST, "INVALID_PLAN", "plan required"));
        mvc.perform(post("/billing/checkout").with(authenticatedAs("alice")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_PLAN"));
    }

    @Test
    void portalReturnsUrl() throws Exception {
        when(subscriptionService.openPortal(any(), eq("club-1")))
                .thenReturn(new PortalSessionDto("https://billing.stripe.com/p/session/test_1"));
        mvc.perform(post("/billing/portal").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"clubId\":\"club-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").value("https://billing.stripe.com/p/session/test_1"));
    }

    @Test
    void portalWithoutAccountIs404() throws Exception {
        when(subscriptionService.openPortal(any(), isNull()))
                .thenThrow(new BillingException(HttpStatus.NOT_FOUND, "NO_BILLING_ACCOUNT", "none"));
        mvc.perform(post("/billing/portal").with(authenticatedAs("alice")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NO_BILLING_ACCOUNT"));
    }

    @Test
    void subscriptionReturnsStatus() throws Exception {
        when(subscriptionService.getStatus(argThat(u -> "alice".equals(u.getId())))).thenReturn(new SubscriptionStatusDto(
                true, "CLUB", null,
                List.of(new ClubSubscriptionDto("club-1", "Lakeside Runners", "MEMBER",
                        new SubscriptionInfoDto("CLUB", "active", true, Instant.parse("2027-01-12T00:00:00Z"), false)))));
        mvc.perform(get("/billing/subscription").with(authenticatedAs("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.premium").value(true))
                .andExpect(jsonPath("$.data.premiumSource").value("CLUB"))
                .andExpect(jsonPath("$.data.clubs[0].role").value("MEMBER"))
                .andExpect(jsonPath("$.data.clubs[0].subscription.status").value("active"))
                .andExpect(jsonPath("$.data.clubs[0].subscription.currentPeriodEnd").value("2027-01-12T00:00:00Z"));
    }

    @Test
    void badRequestBodiesComeBackInTheErrorEnvelope() throws Exception {
        mvc.perform(post("/billing/checkout").with(authenticatedAs("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        mvc.perform(post("/billing/checkout").with(authenticatedAs("alice"))
                        .contentType(MediaType.TEXT_PLAIN).content("plan=CLUB"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void storageFailureIs503InTheErrorEnvelope() throws Exception {
        when(subscriptionService.getStatus(any())).thenThrow(new IllegalStateException("read billing failed"));
        mvc.perform(get("/billing/subscription").with(authenticatedAs("alice")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("FB_003"));
    }
}

package com.trego.controller;

import com.trego.config.BillingProperties;
import com.trego.config.SecurityConfig;
import com.trego.model.BillingOwnerType;
import com.trego.repository.BillingRepository;
import com.trego.repository.ClubRepository;
import com.trego.service.FakeStripeGateway;
import com.trego.service.InMemoryBillingRepository;
import com.trego.service.InMemoryClubRepository;
import com.trego.service.PremiumAccessService;
import com.trego.service.StripeGateway;
import com.trego.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static com.trego.service.StripeTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End to end over HTTP: real signature verification, real service, in-memory Firestore stand-ins. */
@WebMvcTest(StripeWebhookController.class)
@Import({SecurityConfig.class, StripeWebhookControllerTest.Wiring.class})
@TestPropertySource(properties = {
        "cors.allowed-origins=http://localhost:3000",
        // Bound through application.yml's billing.* keys, as in production.
        "STRIPE_WEBHOOK_SECRET=" + WEBHOOK_SECRET,
        "STRIPE_PRICE_INDIVIDUAL_MONTHLY=" + PRICE_INDIVIDUAL,
        "STRIPE_PRICE_CLUB_MONTHLY=" + PRICE_CLUB
})
class StripeWebhookControllerTest extends SecuredControllerTestBase {

    @TestConfiguration
    static class Wiring {
        @Bean BillingProperties billingProperties() { return new BillingProperties(); }
        @Bean InMemoryBillingRepository billingRepository() { return new InMemoryBillingRepository(); }
        @Bean InMemoryClubRepository clubRepository() { return new InMemoryClubRepository(); }
        @Bean StripeGateway stripeGateway(BillingProperties p) { return new FakeStripeGateway(p); }
        @Bean PremiumAccessService premiumAccessService(BillingRepository b, ClubRepository c) {
            return new PremiumAccessService(b, c);
        }
        @Bean SubscriptionService subscriptionService(BillingProperties p, StripeGateway g, BillingRepository b,
                                                      ClubRepository c, PremiumAccessService pa) {
            return new SubscriptionService(p, g, b, c, pa);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired InMemoryBillingRepository billing;

    private final long now = Instant.now().getEpochSecond();

    private String subscriptionEvent() {
        return event("evt_http_1", "customer.subscription.created", now,
                subscription("sub_http", "cus_http", "active", PRICE_INDIVIDUAL, "USER", "alice",
                        "INDIVIDUAL_PREMIUM", now + 2_592_000L, false));
    }

    @Test
    void signedEventIsAcceptedWithoutAuthAndUpdatesBilling() throws Exception {
        String payload = subscriptionEvent();
        mvc.perform(post("/billing/webhook").contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", sign(payload)).content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("APPLIED"));
        assertThat(billing.find(BillingOwnerType.USER, "alice").orElseThrow().getStatus()).isEqualTo("active");
        assertThat(billing.userMirror.get("alice")).containsExactly("PREMIUM", "sub_http");
    }

    @Test
    void unsignedEventIsRejected() throws Exception {
        mvc.perform(post("/billing/webhook").contentType(MediaType.APPLICATION_JSON).content(subscriptionEvent()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_SIGNATURE"));
        assertThat(billing.records).isEmpty();
    }

    @Test
    void wronglySignedEventIsRejected() throws Exception {
        String payload = subscriptionEvent();
        mvc.perform(post("/billing/webhook").contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", signatureHeader(payload, "whsec_attacker", now)).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_SIGNATURE"));
        assertThat(billing.records).isEmpty();
    }

    @Test
    void unhandledEventTypeIsAcknowledged() throws Exception {
        String payload = event("evt_http_2", "invoice.paid", now, "{\"id\":\"in_1\",\"object\":\"invoice\"}");
        mvc.perform(post("/billing/webhook").contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", sign(payload)).content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("IGNORED"));
    }
}

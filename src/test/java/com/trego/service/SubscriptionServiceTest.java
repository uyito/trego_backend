package com.trego.service;

import com.trego.dto.billing.CheckoutSessionDto;
import com.trego.dto.billing.ClubDto;
import com.trego.dto.billing.PlanDto;
import com.trego.dto.billing.SubscriptionStatusDto;
import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Plan;
import com.trego.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;

import static com.trego.service.StripeTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubscriptionServiceTest {

    private BillingTestSupport t;
    private User alice;
    private final long now = Instant.now().getEpochSecond();
    private final long periodEnd = now + 30L * 24 * 3600;

    @BeforeEach
    void setUp() {
        t = new BillingTestSupport();
        alice = BillingTestSupport.user("alice");
    }

    private SubscriptionService.WebhookOutcome deliver(String eventJson) {
        return t.subscriptions.handleWebhook(eventJson, sign(eventJson));
    }

    private static void assertBillingError(Runnable r, HttpStatus status, String code) {
        assertThatThrownBy(r::run)
                .isInstanceOf(BillingException.class)
                .satisfies(e -> {
                    BillingException be = (BillingException) e;
                    assertThat(be.getStatus()).isEqualTo(status);
                    assertThat(be.getCode()).isEqualTo(code);
                });
    }

    // ------------------------------------------------------------ plans

    @Test
    void listsBothPlansWithApprovedPrices() {
        List<PlanDto> plans = t.subscriptions.listPlans();
        assertThat(plans).extracting(PlanDto::plan).containsExactly("INDIVIDUAL_PREMIUM", "CLUB");
        assertThat(plans.get(0).unitAmountCents()).isEqualTo(799);
        assertThat(plans.get(1).unitAmountCents()).isEqualTo(9900);
        assertThat(plans).allMatch(PlanDto::available);
    }

    @Test
    void plansShowUnavailableWhenPriceNotConfigured() {
        t.props.setPriceClubMonthly("");
        List<PlanDto> plans = t.subscriptions.listPlans();
        assertThat(plans.get(0).available()).isTrue();
        assertThat(plans.get(1).available()).isFalse();
    }

    // ------------------------------------------------------------ checkout

    @Test
    void individualCheckoutCreatesCustomerAndSessionWithOwnerMetadata() {
        CheckoutSessionDto dto = t.subscriptions.startCheckout(alice, "individual_premium", null);

        assertThat(dto.url()).startsWith("https://checkout.stripe.com/");
        assertThat(t.stripe.customersCreated).hasSize(1);
        var req = t.stripe.checkoutRequests.get(0);
        assertThat(req.priceId()).isEqualTo(PRICE_INDIVIDUAL);
        assertThat(req.customerId()).isEqualTo("cus_test_1");
        assertThat(req.clientReferenceId()).isEqualTo("USER:alice");
        assertThat(req.metadata()).containsEntry("ownerType", "USER").containsEntry("ownerId", "alice")
                .containsEntry("plan", "INDIVIDUAL_PREMIUM").containsEntry("userId", "alice");
        assertThat(req.successUrl()).isEqualTo("https://app.trego.test/billing/success?session_id={CHECKOUT_SESSION_ID}");
        assertThat(req.cancelUrl()).isEqualTo("https://app.trego.test/billing/cancel");
        // Customer stored, but nothing becomes active until Stripe's webhook says so.
        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStripeCustomerId()).isEqualTo("cus_test_1");
        assertThat(r.isEntitled()).isFalse();
    }

    @Test
    void secondCheckoutReusesStripeCustomer() {
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.stripe.customersCreated).hasSize(1);
        assertThat(t.stripe.checkoutRequests).extracting(r -> r.customerId()).containsOnly("cus_test_1");
    }

    @Test
    void checkoutRejectsUnknownPlan() {
        assertBillingError(() -> t.subscriptions.startCheckout(alice, "GOLD", null), HttpStatus.BAD_REQUEST, "INVALID_PLAN");
        assertBillingError(() -> t.subscriptions.startCheckout(alice, null, null), HttpStatus.BAD_REQUEST, "INVALID_PLAN");
    }

    @Test
    void checkoutRefusesWhenStripeNotConfigured() {
        t.props.setStripeSecretKey("");
        assertBillingError(() -> t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null),
                HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED");
        assertThat(t.stripe.checkoutRequests).isEmpty();
    }

    @Test
    void checkoutRefusesWhenPriceNotConfigured() {
        t.props.setPriceIndividualMonthly(" ");
        assertBillingError(() -> t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null),
                HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED");
    }

    @Test
    void checkoutRefusesWhenAlreadySubscribed() {
        deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));
        assertBillingError(() -> t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null),
                HttpStatus.CONFLICT, "ALREADY_SUBSCRIBED");
    }

    @Test
    void checkoutMapsStripeFailureToBadGateway() {
        t.stripe.failNextCall = true;
        assertBillingError(() -> t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null),
                HttpStatus.BAD_GATEWAY, "EXT_002");
    }

    @Test
    void clubCheckoutIsForTheOwnerOnly() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        User bob = BillingTestSupport.user("bob");
        t.clubService.join(bob, club.joinCode());

        assertBillingError(() -> t.subscriptions.startCheckout(alice, "CLUB", null), HttpStatus.BAD_REQUEST, "CLUB_ID_REQUIRED");
        assertBillingError(() -> t.subscriptions.startCheckout(bob, "CLUB", club.id()), HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER");
        User stranger = BillingTestSupport.user("stranger");
        assertBillingError(() -> t.subscriptions.startCheckout(stranger, "CLUB", club.id()), HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND");

        t.subscriptions.startCheckout(alice, "CLUB", club.id());
        var req = t.stripe.checkoutRequests.get(0);
        assertThat(req.priceId()).isEqualTo(PRICE_CLUB);
        assertThat(req.metadata()).containsEntry("ownerType", "CLUB").containsEntry("ownerId", club.id());
        assertThat(req.clientReferenceId()).isEqualTo("CLUB:" + club.id());
    }

    // ------------------------------------------------------------ portal

    @Test
    void portalNeedsABillingAccount() {
        assertBillingError(() -> t.subscriptions.openPortal(alice, null), HttpStatus.NOT_FOUND, "NO_BILLING_ACCOUNT");
    }

    @Test
    void portalOpensForStoredCustomer() {
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        String url = t.subscriptions.openPortal(alice, null).url();
        assertThat(url).startsWith("https://billing.stripe.com/");
        assertThat(t.stripe.portalRequests.get(0)).containsExactly("cus_test_1", "https://app.trego.test/settings/billing");
    }

    @Test
    void clubPortalIsForTheOwnerOnly() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        User bob = BillingTestSupport.user("bob");
        t.clubService.join(bob, club.joinCode());
        t.subscriptions.startCheckout(alice, "CLUB", club.id());

        assertBillingError(() -> t.subscriptions.openPortal(bob, club.id()), HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER");
        assertThat(t.subscriptions.openPortal(alice, club.id()).url()).contains("billing.stripe.com");
    }

    // ------------------------------------------------------------ webhook

    @Test
    void webhookRejectsBadSignature() {
        String payload = event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false));
        String forged = signatureHeader(payload, "whsec_wrong", now);
        assertBillingError(() -> t.subscriptions.handleWebhook(payload, forged), HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE");
        assertBillingError(() -> t.subscriptions.handleWebhook(payload, null), HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE");
        assertThat(t.billing.records).isEmpty();
    }

    @Test
    void webhookRejectsTamperedPayload() {
        String payload = event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false));
        String header = sign(payload);
        String tampered = payload.replace("\"alice\"", "\"mallory\"");
        assertBillingError(() -> t.subscriptions.handleWebhook(tampered, header), HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE");
    }

    @Test
    void webhookRejectsStaleSignatureTimestamp() {
        String payload = event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false));
        String old = signatureHeader(payload, WEBHOOK_SECRET, now - 3600);
        assertBillingError(() -> t.subscriptions.handleWebhook(payload, old), HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE");
    }

    @Test
    void webhookRefusesWhenSecretNotConfigured() {
        t.props.setStripeWebhookSecret("");
        String payload = event("evt_1", "invoice.paid", now, "{\"id\":\"in_1\",\"object\":\"invoice\"}");
        assertBillingError(() -> t.subscriptions.handleWebhook(payload, sign(payload)),
                HttpStatus.SERVICE_UNAVAILABLE, "WEBHOOK_NOT_CONFIGURED");
    }

    @Test
    void subscriptionCreatedActivatesIndividualPremium() {
        var outcome = deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));

        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.APPLIED);
        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStatus()).isEqualTo("active");
        assertThat(r.getPlan()).isEqualTo(Plan.INDIVIDUAL_PREMIUM);
        assertThat(r.getStripeSubscriptionId()).isEqualTo("sub_1");
        assertThat(r.getStripeCustomerId()).isEqualTo("cus_x");
        assertThat(r.getCurrentPeriodEnd()).isEqualTo(Instant.ofEpochSecond(periodEnd));
        assertThat(t.billing.userMirror.get("alice")).containsExactly("PREMIUM", "sub_1");
        assertThat(t.premium.hasPremium(alice)).isTrue();
    }

    @Test
    void subscriptionDeletedRemovesPremium() {
        deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));
        deliver(event("evt_2", "customer.subscription.deleted", now + 10,
                subscription("sub_1", "cus_x", "canceled", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));

        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStatus()).isEqualTo("canceled");
        assertThat(t.billing.userMirror.get("alice")).containsExactly("FREE", null);
        assertThat(t.premium.hasPremium(alice)).isFalse();
    }

    @Test
    void pastDueKeepsAccessWhileStripeRetries() {
        deliver(event("evt_1", "customer.subscription.updated", now,
                subscription("sub_1", "cus_x", "past_due", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));
        assertThat(t.premium.hasPremium(alice)).isTrue();
        deliver(event("evt_2", "customer.subscription.updated", now + 5,
                subscription("sub_1", "cus_x", "unpaid", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));
        assertThat(t.premium.hasPremium(alice)).isFalse();
    }

    @Test
    void cancelAtPeriodEndIsRecordedAndStillActive() {
        deliver(event("evt_1", "customer.subscription.updated", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, true)));
        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.isCancelAtPeriodEnd()).isTrue();
        assertThat(r.isEntitled()).isTrue();
    }

    @Test
    void olderEventArrivingLateIsIgnored() {
        deliver(event("evt_2", "customer.subscription.deleted", now + 10,
                subscription("sub_1", "cus_x", "canceled", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));
        var outcome = deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));

        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.IGNORED);
        assertThat(t.billing.find(BillingOwnerType.USER, "alice").orElseThrow().getStatus()).isEqualTo("canceled");
    }

    @Test
    void redeliveredEventIsIdempotent() {
        String payload = event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false));
        deliver(payload);
        deliver(payload);
        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStatus()).isEqualTo("active");
        assertThat(r.getStripeSubscriptionId()).isEqualTo("sub_1");
    }

    @Test
    void oldSubscriptionEndingDoesNotCancelNewActiveOne() {
        deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_new", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));
        var outcome = deliver(event("evt_2", "customer.subscription.deleted", now + 5,
                subscription("sub_old", "cus_x", "canceled", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false)));

        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.IGNORED);
        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStripeSubscriptionId()).isEqualTo("sub_new");
        assertThat(r.isEntitled()).isTrue();
    }

    @Test
    void checkoutCompletedLinksCustomerAndSubscriptionWithoutActivating() {
        deliver(event("evt_1", "checkout.session.completed", now,
                checkoutSession("cs_1", "cus_x", "sub_1", "USER", "alice", "INDIVIDUAL_PREMIUM")));
        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStripeCustomerId()).isEqualTo("cus_x");
        assertThat(r.getStripeSubscriptionId()).isEqualTo("sub_1");
        assertThat(r.getPlan()).isEqualTo(Plan.INDIVIDUAL_PREMIUM);
        assertThat(r.isEntitled()).isFalse();
    }

    @Test
    void eventsWithoutTregoMetadataAreIgnored() {
        var outcome = deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, null, null, null, periodEnd, false)));
        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.IGNORED);
        assertThat(t.billing.records).isEmpty();
    }

    @Test
    void mismatchedPlanAndOwnerTypeIsIgnored() {
        var outcome = deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_CLUB, "USER", "alice", "CLUB", periodEnd, false)));
        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.IGNORED);
        assertThat(t.premium.hasPremium(alice)).isFalse();
    }

    @Test
    void unhandledEventTypesAreAcknowledged() {
        var outcome = deliver(event("evt_1", "invoice.paid", now, "{\"id\":\"in_1\",\"object\":\"invoice\"}"));
        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.IGNORED);
    }

    @Test
    void eventFromDifferentApiVersionStillParses() {
        var outcome = deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, false),
                "2020-08-27"));
        assertThat(outcome).isEqualTo(SubscriptionService.WebhookOutcome.APPLIED);
        assertThat(t.premium.hasPremium(alice)).isTrue();
    }

    @Test
    void activeClubPlanGivesEveryMemberPremium() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        User bob = BillingTestSupport.user("bob");
        t.clubService.join(bob, club.joinCode());
        assertThat(t.premium.hasPremium(bob)).isFalse();

        deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_c", "cus_c", "active", PRICE_CLUB, "CLUB", club.id(), "CLUB", periodEnd, false)));

        assertThat(t.premium.hasPremium(bob)).isTrue();
        assertThat(t.premium.premiumSource(bob)).isEqualTo(PremiumAccessService.Source.CLUB);
        assertThat(t.premium.hasPremium(alice)).isTrue();
        // Club subscriptions never touch a user's own subscription fields.
        assertThat(t.billing.userMirror).isEmpty();

        deliver(event("evt_2", "customer.subscription.deleted", now + 1,
                subscription("sub_c", "cus_c", "canceled", PRICE_CLUB, "CLUB", club.id(), "CLUB", periodEnd, false)));
        assertThat(t.premium.hasPremium(bob)).isFalse();
    }

    // ------------------------------------------------------------ status

    @Test
    void statusForFreeUser() {
        SubscriptionStatusDto s = t.subscriptions.getStatus(alice);
        assertThat(s.premium()).isFalse();
        assertThat(s.premiumSource()).isNull();
        assertThat(s.individual()).isNull();
        assertThat(s.clubs()).isEmpty();
    }

    @Test
    void statusAfterCheckoutStartedButNotPaidHasNoIndividualSubscription() {
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.subscriptions.getStatus(alice).individual()).isNull();
    }

    @Test
    void statusShowsIndividualAndClubs() {
        deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_1", "cus_x", "active", PRICE_INDIVIDUAL, "USER", "alice", "INDIVIDUAL_PREMIUM", periodEnd, true)));
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");

        SubscriptionStatusDto s = t.subscriptions.getStatus(alice);
        assertThat(s.premium()).isTrue();
        assertThat(s.premiumSource()).isEqualTo("INDIVIDUAL");
        assertThat(s.individual().plan()).isEqualTo("INDIVIDUAL_PREMIUM");
        assertThat(s.individual().status()).isEqualTo("active");
        assertThat(s.individual().cancelAtPeriodEnd()).isTrue();
        assertThat(s.clubs()).hasSize(1);
        assertThat(s.clubs().get(0).role()).isEqualTo("OWNER");
        assertThat(s.clubs().get(0).subscription()).isNull();
    }

    @Test
    void successUrlKeepsExistingQueryString() {
        assertThat(SubscriptionService.withSessionIdParam("https://x.test/ok?src=app"))
                .isEqualTo("https://x.test/ok?src=app&session_id={CHECKOUT_SESSION_ID}");
        assertThat(SubscriptionService.withSessionIdParam("https://x.test/ok?s={CHECKOUT_SESSION_ID}"))
                .isEqualTo("https://x.test/ok?s={CHECKOUT_SESSION_ID}");
    }

    // ------------------------------------------------------------ review fixes

    @Test
    void sameSecondCreatedAfterUpdatedKeepsStripesCurrentState() {
        String active = subscription("sub_1", "cus_1", "active", PRICE_INDIVIDUAL, "USER", "alice",
                "INDIVIDUAL_PREMIUM", periodEnd, false);
        String incomplete = subscription("sub_1", "cus_1", "incomplete", PRICE_INDIVIDUAL, "USER", "alice",
                "INDIVIDUAL_PREMIUM", periodEnd, false);
        t.stripe.setLiveSubscription(active);

        deliver(event("evt_2", "customer.subscription.updated", now, active));
        deliver(event("evt_1", "customer.subscription.created", now, incomplete));

        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStatus()).isEqualTo("active");
        assertThat(t.premium.hasPremium(alice)).isTrue();
    }

    @Test
    void webhookStoresLiveSubscriptionNotEventSnapshot() {
        long laterEnd = periodEnd + 3600;
        t.stripe.setLiveSubscription(subscription("sub_1", "cus_1", "active", PRICE_INDIVIDUAL, "USER", "alice",
                "INDIVIDUAL_PREMIUM", laterEnd, true));
        deliver(event("evt_1", "customer.subscription.updated", now,
                subscription("sub_1", "cus_1", "trialing", PRICE_INDIVIDUAL, "USER", "alice",
                        "INDIVIDUAL_PREMIUM", periodEnd, false)));

        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStatus()).isEqualTo("active");
        assertThat(r.getCurrentPeriodEnd()).isEqualTo(Instant.ofEpochSecond(laterEnd));
        assertThat(r.isCancelAtPeriodEnd()).isTrue();
        assertThat(t.stripe.subscriptionReads).isEqualTo(1);
    }

    @Test
    void webhookReturns502WhenStripeReadFailsSoStripeRetries() {
        String payload = event("evt_1", "customer.subscription.updated", now,
                subscription("sub_1", "cus_1", "active", PRICE_INDIVIDUAL, "USER", "alice",
                        "INDIVIDUAL_PREMIUM", periodEnd, false));
        String sig = sign(payload);
        t.stripe.liveSubscriptions.clear();
        // Parse succeeds, then the subscription read fails.
        FakeStripeGateway failing = new FakeStripeGateway(t.props) {
            @Override
            public com.stripe.model.Subscription retrieveSubscription(String id)
                    throws com.stripe.exception.StripeException {
                throw new com.stripe.exception.ApiConnectionException("simulated outage");
            }
        };
        SubscriptionService svc = new SubscriptionService(t.props, failing, t.billing, t.clubs, t.premium);
        assertBillingError(() -> svc.handleWebhook(payload, sig), HttpStatus.BAD_GATEWAY, "EXT_002");
        assertThat(t.billing.find(BillingOwnerType.USER, "alice")).isEmpty();
    }

    @Test
    void secondCheckoutExpiresTheFirstOpenSession() {
        CheckoutSessionDto first = t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        CheckoutSessionDto second = t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);

        assertThat(t.stripe.expiredSessions).containsExactly(first.sessionId());
        assertThat(t.billing.find(BillingOwnerType.USER, "alice").orElseThrow().getPendingCheckoutSessionId())
                .isEqualTo(second.sessionId());
        assertThat(t.stripe.customersCreated).hasSize(1);
    }

    @Test
    void checkoutIsRefusedWhileAPaidSessionAwaitsItsWebhook() {
        CheckoutSessionDto first = t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        t.stripe.sessionStatus.put(first.sessionId(), "complete");

        assertBillingError(() -> t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null),
                HttpStatus.CONFLICT, "CHECKOUT_IN_PROGRESS");
        assertThat(t.stripe.checkoutRequests).hasSize(1);
    }

    @Test
    void checkoutCompletedClearsPendingSessionSoALaterCheckoutCanStart() {
        CheckoutSessionDto first = t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        t.stripe.sessionStatus.put(first.sessionId(), "complete");
        deliver(event("evt_1", "checkout.session.completed", now,
                checkoutSession(first.sessionId(), "cus_test_1", "sub_1", "USER", "alice", "INDIVIDUAL_PREMIUM")));
        assertThat(t.billing.find(BillingOwnerType.USER, "alice").orElseThrow().getPendingCheckoutSessionId()).isNull();

        // e.g. the subscription later lapsed and they buy again
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.stripe.checkoutRequests).hasSize(2);
    }

    @Test
    void expiredEarlierSessionIsNotExpiredAgain() {
        CheckoutSessionDto first = t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        t.stripe.sessionStatus.put(first.sessionId(), "expired");
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.stripe.expiredSessions).isEmpty();
    }

    @Test
    void customerCreationUsesOwnerIdempotencyKey() {
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.stripe.customerIdempotencyKeys).containsExactly("trego-customer-USER-alice");
    }

    @Test
    void promotionCodesAreOffUnlessConfigured() {
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.stripe.checkoutRequests.get(0).allowPromotionCodes()).isFalse();

        t.props.setAllowPromotionCodes(true);
        t.stripe.sessionStatus.clear();
        t.subscriptions.startCheckout(alice, "INDIVIDUAL_PREMIUM", null);
        assertThat(t.stripe.checkoutRequests.get(1).allowPromotionCodes()).isTrue();
    }

    @Test
    void secondActiveSubscriptionIsKeptAndFlagged() {
        deliver(event("evt_1", "customer.subscription.created", now,
                subscription("sub_old", "cus_1", "active", PRICE_INDIVIDUAL, "USER", "alice",
                        "INDIVIDUAL_PREMIUM", periodEnd, false)));
        deliver(event("evt_2", "customer.subscription.created", now + 1,
                subscription("sub_new", "cus_1", "active", PRICE_INDIVIDUAL, "USER", "alice",
                        "INDIVIDUAL_PREMIUM", periodEnd, false)));
        // the older one being cancelled for the refund must not end access
        deliver(event("evt_3", "customer.subscription.deleted", now + 2,
                subscription("sub_old", "cus_1", "canceled", PRICE_INDIVIDUAL, "USER", "alice",
                        "INDIVIDUAL_PREMIUM", periodEnd, false)));

        BillingRecord r = t.billing.find(BillingOwnerType.USER, "alice").orElseThrow();
        assertThat(r.getStripeSubscriptionId()).isEqualTo("sub_new");
        assertThat(r.isEntitled()).isTrue();
    }
}

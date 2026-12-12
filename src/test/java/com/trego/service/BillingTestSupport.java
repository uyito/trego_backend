package com.trego.service;

import com.trego.config.BillingProperties;
import com.trego.model.User;

import java.util.List;

/** Wires the billing services over in-memory stores and a fake Stripe gateway. */
public class BillingTestSupport {

    public final BillingProperties props = configuredProps();
    public final InMemoryBillingRepository billing = new InMemoryBillingRepository();
    public final InMemoryClubRepository clubs = new InMemoryClubRepository();
    public final FakeStripeGateway stripe = new FakeStripeGateway(props);
    public final PremiumAccessService premium = new PremiumAccessService(billing, clubs);
    public final SubscriptionService subscriptions = new SubscriptionService(props, stripe, billing, clubs, premium);
    public final ClubService clubService = new ClubService(clubs, premium, props);

    public static BillingProperties configuredProps() {
        BillingProperties p = new BillingProperties();
        p.setStripeSecretKey("sk_test_fixture_not_a_real_key");
        p.setStripeWebhookSecret(StripeTestFixtures.WEBHOOK_SECRET);
        p.setPriceIndividualMonthly(StripeTestFixtures.PRICE_INDIVIDUAL);
        p.setPriceClubMonthly(StripeTestFixtures.PRICE_CLUB);
        p.setSuccessUrl("https://app.trego.test/billing/success");
        p.setCancelUrl("https://app.trego.test/billing/cancel");
        p.setPortalReturnUrl("https://app.trego.test/settings/billing");
        return p;
    }

    public static User user(String uid) {
        User u = new User();
        u.setId(uid);
        u.setEmail(uid + "@test.example");
        u.setFirstName("Test");
        u.setLastName("User");
        u.setActive(true);
        u.setEmailVerified(true);
        u.setRoles(new java.util.ArrayList<>(List.of("USER")));
        return u;
    }
}

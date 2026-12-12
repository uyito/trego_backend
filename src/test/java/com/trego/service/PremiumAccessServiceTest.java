package com.trego.service;

import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PremiumAccessServiceTest {

    private BillingTestSupport t;
    private User alice;

    @BeforeEach
    void setUp() {
        t = new BillingTestSupport();
        alice = BillingTestSupport.user("alice");
    }

    private void individual(String status) {
        BillingRecord r = new BillingRecord(BillingOwnerType.USER, "alice");
        r.setStatus(status);
        t.billing.put(r);
    }

    @Test
    void freeUserHasNoPremium() {
        assertThat(t.premium.hasPremium(alice)).isFalse();
        assertThat(t.premium.premiumSource(alice)).isNull();
        assertThat(t.premium.hasPremium(null)).isFalse();
    }

    @Test
    void entitledStatusesGrantPremium() {
        for (String s : List.of("active", "trialing", "past_due")) {
            individual(s);
            assertThat(t.premium.premiumSource(alice)).as(s).isEqualTo(PremiumAccessService.Source.INDIVIDUAL);
        }
        for (String s : List.of("canceled", "unpaid", "incomplete", "incomplete_expired", "paused", "none")) {
            individual(s);
            assertThat(t.premium.hasPremium(alice)).as(s).isFalse();
        }
    }

    @Test
    void newAccountTrialCountsUntilItEnds() {
        alice.setTrialEndDate(LocalDateTime.now().plusDays(3));
        assertThat(t.premium.premiumSource(alice)).isEqualTo(PremiumAccessService.Source.TRIAL);
        alice.setTrialEndDate(LocalDateTime.now().minusDays(1));
        assertThat(t.premium.hasPremium(alice)).isFalse();
    }

    @Test
    void subscriptionStatusOnUserDocumentAloneDoesNotGrantPremium() {
        // users/{uid}.subscriptionStatus is a display mirror; only billing records grant access.
        alice.setSubscriptionStatus("PREMIUM");
        assertThat(t.premium.hasPremium(alice)).isFalse();
    }

    @Test
    void adminsHavePremium() {
        alice.setRoles(new ArrayList<>(List.of("USER", "ADMIN")));
        assertThat(t.premium.premiumSource(alice)).isEqualTo(PremiumAccessService.Source.ADMIN);
    }
}

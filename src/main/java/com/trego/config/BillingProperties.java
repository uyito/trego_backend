package com.trego.config;

import com.trego.model.Plan;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Stripe and billing settings, all from environment variables (see application.yml).
 * Nothing here is hard-coded: price IDs differ between Stripe test mode and live mode.
 */
@ConfigurationProperties(prefix = "billing")
public class BillingProperties {

    /** STRIPE_SECRET_KEY: sk_test_... in test mode, sk_live_... in production. */
    private String stripeSecretKey = "";
    /** STRIPE_WEBHOOK_SECRET: whsec_... signing secret of the webhook endpoint. */
    private String stripeWebhookSecret = "";
    /** STRIPE_PRICE_INDIVIDUAL_MONTHLY: price_... for the $7.99/month Individual Premium plan. */
    private String priceIndividualMonthly = "";
    /** STRIPE_PRICE_CLUB_MONTHLY: price_... for the $99/month Club plan. */
    private String priceClubMonthly = "";
    /** BILLING_SUCCESS_URL: where Checkout sends the buyer after paying. */
    private String successUrl = "";
    /** BILLING_CANCEL_URL: where Checkout sends the buyer if they back out. */
    private String cancelUrl = "";
    /** BILLING_PORTAL_RETURN_URL: where the customer portal's back link goes. */
    private String portalReturnUrl = "";
    /** BILLING_ALLOW_PROMOTION_CODES: show Stripe's promotion-code box in Checkout. Off unless set to true. */
    private boolean allowPromotionCodes = false;
    /** CLUB_MAX_MEMBERS: most members one club can have, owner included. */
    private int clubMaxMembers = 200;

    public String priceIdFor(Plan plan) {
        return switch (plan) {
            case INDIVIDUAL_PREMIUM -> priceIndividualMonthly;
            case CLUB -> priceClubMonthly;
        };
    }

    /** Maps a configured Stripe price ID back to its plan, or null if it is not one of ours. */
    public Plan planForPriceId(String priceId) {
        if (priceId == null || priceId.isBlank()) {
            return null;
        }
        for (Plan p : Plan.values()) {
            if (priceId.equals(priceIdFor(p))) {
                return p;
            }
        }
        return null;
    }

    public boolean isCheckoutConfigured() {
        return notBlank(stripeSecretKey) && notBlank(successUrl) && notBlank(cancelUrl);
    }

    public boolean isWebhookConfigured() {
        return notBlank(stripeWebhookSecret);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    public String getStripeSecretKey() { return stripeSecretKey; }
    public void setStripeSecretKey(String stripeSecretKey) { this.stripeSecretKey = stripeSecretKey; }
    public String getStripeWebhookSecret() { return stripeWebhookSecret; }
    public void setStripeWebhookSecret(String stripeWebhookSecret) { this.stripeWebhookSecret = stripeWebhookSecret; }
    public String getPriceIndividualMonthly() { return priceIndividualMonthly; }
    public void setPriceIndividualMonthly(String priceIndividualMonthly) { this.priceIndividualMonthly = priceIndividualMonthly; }
    public String getPriceClubMonthly() { return priceClubMonthly; }
    public void setPriceClubMonthly(String priceClubMonthly) { this.priceClubMonthly = priceClubMonthly; }
    public String getSuccessUrl() { return successUrl; }
    public void setSuccessUrl(String successUrl) { this.successUrl = successUrl; }
    public String getCancelUrl() { return cancelUrl; }
    public void setCancelUrl(String cancelUrl) { this.cancelUrl = cancelUrl; }
    public String getPortalReturnUrl() { return portalReturnUrl; }
    public void setPortalReturnUrl(String portalReturnUrl) { this.portalReturnUrl = portalReturnUrl; }
    public boolean isAllowPromotionCodes() { return allowPromotionCodes; }
    public void setAllowPromotionCodes(boolean allowPromotionCodes) { this.allowPromotionCodes = allowPromotionCodes; }
    public int getClubMaxMembers() { return clubMaxMembers; }
    public void setClubMaxMembers(int clubMaxMembers) { this.clubMaxMembers = clubMaxMembers; }
}

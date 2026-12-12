package com.trego.service;

import com.stripe.Stripe;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Stripe webhook test fixtures: event JSON shaped like Stripe's test-mode events, signed the
 * way Stripe signs them (HMAC-SHA256 over "timestamp.payload"). Never calls Stripe.
 */
public final class StripeTestFixtures {

    public static final String WEBHOOK_SECRET = "whsec_test_trego_fixture_secret";
    public static final String PRICE_INDIVIDUAL = "price_test_individual_monthly";
    public static final String PRICE_CLUB = "price_test_club_monthly";

    private StripeTestFixtures() {
    }

    public static String signatureHeader(String payload, String secret, long timestamp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] sig = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(sig);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sign(String payload) {
        return signatureHeader(payload, WEBHOOK_SECRET, Instant.now().getEpochSecond());
    }

    public static String event(String id, String type, long created, String dataObjectJson) {
        return event(id, type, created, dataObjectJson, Stripe.API_VERSION);
    }

    public static String event(String id, String type, long created, String dataObjectJson, String apiVersion) {
        return "{"
                + "\"id\":\"" + id + "\","
                + "\"object\":\"event\","
                + "\"api_version\":\"" + apiVersion + "\","
                + "\"created\":" + created + ","
                + "\"livemode\":false,"
                + "\"pending_webhooks\":1,"
                + "\"type\":\"" + type + "\","
                + "\"data\":{\"object\":" + dataObjectJson + "}"
                + "}";
    }

    public static String subscription(String subId, String customerId, String status, String priceId,
                                      String ownerType, String ownerId, String plan,
                                      long currentPeriodEnd, boolean cancelAtPeriodEnd) {
        return "{"
                + "\"id\":\"" + subId + "\","
                + "\"object\":\"subscription\","
                + "\"customer\":\"" + customerId + "\","
                + "\"status\":\"" + status + "\","
                + "\"livemode\":false,"
                + "\"cancel_at_period_end\":" + cancelAtPeriodEnd + ","
                + "\"current_period_end\":" + currentPeriodEnd + ","
                + "\"metadata\":" + metadata(ownerType, ownerId, plan) + ","
                + "\"items\":{\"object\":\"list\",\"has_more\":false,\"url\":\"/v1/subscription_items\",\"data\":[{"
                + "\"id\":\"si_" + subId + "\",\"object\":\"subscription_item\","
                + "\"price\":{\"id\":\"" + priceId + "\",\"object\":\"price\",\"currency\":\"usd\"}"
                + "}]}"
                + "}";
    }

    public static String checkoutSession(String sessionId, String customerId, String subId,
                                         String ownerType, String ownerId, String plan) {
        return "{"
                + "\"id\":\"" + sessionId + "\","
                + "\"object\":\"checkout.session\","
                + "\"mode\":\"subscription\","
                + "\"status\":\"complete\","
                + "\"payment_status\":\"paid\","
                + "\"customer\":\"" + customerId + "\","
                + "\"subscription\":\"" + subId + "\","
                + "\"client_reference_id\":\"" + ownerType + ":" + ownerId + "\","
                + "\"livemode\":false,"
                + "\"metadata\":" + metadata(ownerType, ownerId, plan)
                + "}";
    }

    private static String metadata(String ownerType, String ownerId, String plan) {
        if (ownerType == null) {
            return "{}";
        }
        return "{\"ownerType\":\"" + ownerType + "\",\"ownerId\":\"" + ownerId + "\",\"plan\":\"" + plan + "\"}";
    }
}

package com.trego.service;

import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.StripeObject;
import com.stripe.model.Subscription;
import com.trego.config.BillingProperties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Records outgoing Stripe calls instead of making them. Webhook parsing uses the real
 * stripe-java signature check against the configured test secret.
 */
public class FakeStripeGateway implements StripeGateway {

    public final List<Map<String, String>> customersCreated = new ArrayList<>();
    public final List<CheckoutRequest> checkoutRequests = new ArrayList<>();
    public final List<String[]> portalRequests = new ArrayList<>();
    public final List<String> customerIdempotencyKeys = new ArrayList<>();
    public final List<String> expiredSessions = new ArrayList<>();
    /** Checkout session id -> status; sessions this fake created start "open". */
    public final Map<String, String> sessionStatus = new HashMap<>();
    /** Subscription id -> state Stripe "has now". Set by tests; else the latest one seen in a parsed event. */
    public final Map<String, Subscription> liveSubscriptions = new HashMap<>();
    private final Map<String, Subscription> seenSubscriptions = new HashMap<>();
    public int subscriptionReads = 0;
    public boolean failNextCall = false;
    private final StripeApiGateway realParser;
    private int customerSeq = 0;

    public FakeStripeGateway(BillingProperties props) {
        this.realParser = new StripeApiGateway(props);
    }

    private void maybeFail() throws StripeException {
        if (failNextCall) {
            failNextCall = false;
            throw new ApiConnectionException("simulated Stripe outage");
        }
    }

    @Override
    public String createCustomer(String email, String name, Map<String, String> metadata, String idempotencyKey)
            throws StripeException {
        maybeFail();
        customersCreated.add(metadata);
        customerIdempotencyKeys.add(idempotencyKey);
        return "cus_test_" + (++customerSeq);
    }

    @Override
    public CheckoutSession createCheckoutSession(CheckoutRequest request) throws StripeException {
        maybeFail();
        checkoutRequests.add(request);
        String id = "cs_test_" + checkoutRequests.size();
        sessionStatus.put(id, "open");
        return new CheckoutSession(id, "https://checkout.stripe.com/c/pay/" + id);
    }

    @Override
    public String checkoutSessionStatus(String sessionId) throws StripeException {
        maybeFail();
        return sessionStatus.getOrDefault(sessionId, "expired");
    }

    @Override
    public void expireCheckoutSession(String sessionId) throws StripeException {
        maybeFail();
        expiredSessions.add(sessionId);
        sessionStatus.put(sessionId, "expired");
    }

    @Override
    public Subscription retrieveSubscription(String subscriptionId) throws StripeException {
        maybeFail();
        subscriptionReads++;
        Subscription s = liveSubscriptions.getOrDefault(subscriptionId, seenSubscriptions.get(subscriptionId));
        if (s == null) {
            throw new InvalidRequestException("No such subscription", "id", null, "resource_missing", 404, null);
        }
        return s;
    }

    /** Sets what Stripe returns for a subscription, from fixture JSON. */
    public void setLiveSubscription(String subscriptionJson) {
        Subscription s = com.stripe.net.ApiResource.GSON.fromJson(subscriptionJson, Subscription.class);
        liveSubscriptions.put(s.getId(), s);
    }

    @Override
    public String createPortalSession(String customerId, String returnUrl) throws StripeException {
        maybeFail();
        portalRequests.add(new String[]{customerId, returnUrl});
        return "https://billing.stripe.com/p/session/test_" + customerId;
    }

    @Override
    public Event parseWebhookEvent(String payload, String signatureHeader) throws SignatureVerificationException {
        Event e = realParser.parseWebhookEvent(payload, signatureHeader);
        StripeObject obj = e.getDataObjectDeserializer().getObject().orElse(null);
        if (obj == null) {
            try {
                obj = e.getDataObjectDeserializer().deserializeUnsafe();
            } catch (Exception ignored) {
                // left for the service to handle
            }
        }
        if (obj instanceof Subscription sub) {
            seenSubscriptions.put(sub.getId(), sub);
        }
        return e;
    }
}

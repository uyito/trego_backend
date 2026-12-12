package com.trego.service;

import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.trego.config.BillingProperties;

import java.util.ArrayList;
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
    public String createCustomer(String email, String name, Map<String, String> metadata) throws StripeException {
        maybeFail();
        customersCreated.add(metadata);
        return "cus_test_" + (++customerSeq);
    }

    @Override
    public CheckoutSession createCheckoutSession(CheckoutRequest request) throws StripeException {
        maybeFail();
        checkoutRequests.add(request);
        String id = "cs_test_" + checkoutRequests.size();
        return new CheckoutSession(id, "https://checkout.stripe.com/c/pay/" + id);
    }

    @Override
    public String createPortalSession(String customerId, String returnUrl) throws StripeException {
        maybeFail();
        portalRequests.add(new String[]{customerId, returnUrl});
        return "https://billing.stripe.com/p/session/test_" + customerId;
    }

    @Override
    public Event parseWebhookEvent(String payload, String signatureHeader) throws SignatureVerificationException {
        return realParser.parseWebhookEvent(payload, signatureHeader);
    }
}

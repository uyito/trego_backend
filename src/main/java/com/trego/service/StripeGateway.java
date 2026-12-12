package com.trego.service;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.Subscription;

import java.util.Map;

/**
 * The only place Trego talks to Stripe. Kept behind an interface so tests never call
 * the Stripe API; webhook signature checking runs for real in tests with a test secret.
 */
public interface StripeGateway {

    /** idempotencyKey makes a retried or raced create return the same customer. */
    String createCustomer(String email, String name, Map<String, String> metadata, String idempotencyKey)
            throws StripeException;

    CheckoutSession createCheckoutSession(CheckoutRequest request) throws StripeException;

    /** Status of a Checkout session: "open", "complete" or "expired". */
    String checkoutSessionStatus(String sessionId) throws StripeException;

    /** Expires an open Checkout session so it can no longer be paid. */
    void expireCheckoutSession(String sessionId) throws StripeException;

    /** The subscription as Stripe has it now, read at this library's pinned API version. */
    Subscription retrieveSubscription(String subscriptionId) throws StripeException;

    /** Returns the URL of a new customer-portal session. */
    String createPortalSession(String customerId, String returnUrl) throws StripeException;

    /** Verifies the Stripe-Signature header against the webhook secret and parses the event. */
    Event parseWebhookEvent(String payload, String signatureHeader) throws SignatureVerificationException;

    record CheckoutRequest(String customerId, String priceId, String clientReferenceId,
                           Map<String, String> metadata, String successUrl, String cancelUrl,
                           boolean allowPromotionCodes) {
    }

    record CheckoutSession(String id, String url) {
    }
}

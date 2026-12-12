package com.trego.service;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Customer;
import com.stripe.model.Event;
import com.stripe.model.Subscription;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.CustomerCreateParams;
import com.trego.config.BillingProperties;
import org.springframework.stereotype.Component;

import java.util.Map;

/** StripeGateway backed by stripe-java. Uses per-request API keys, never the global Stripe.apiKey. */
@Component
public class StripeApiGateway implements StripeGateway {

    private final BillingProperties props;

    public StripeApiGateway(BillingProperties props) {
        this.props = props;
    }

    private RequestOptions options(String idempotencyKey) {
        RequestOptions.RequestOptionsBuilder b = RequestOptions.builder().setApiKey(props.getStripeSecretKey());
        if (idempotencyKey != null) {
            b.setIdempotencyKey(idempotencyKey);
        }
        return b.build();
    }

    @Override
    public String createCustomer(String email, String name, Map<String, String> metadata, String idempotencyKey)
            throws StripeException {
        CustomerCreateParams.Builder params = CustomerCreateParams.builder().putAllMetadata(metadata);
        if (email != null && !email.isBlank()) {
            params.setEmail(email);
        }
        if (name != null && !name.isBlank()) {
            params.setName(name);
        }
        return Customer.create(params.build(), options(idempotencyKey)).getId();
    }

    @Override
    public CheckoutSession createCheckoutSession(CheckoutRequest r) throws StripeException {
        com.stripe.param.checkout.SessionCreateParams params = com.stripe.param.checkout.SessionCreateParams.builder()
                .setMode(com.stripe.param.checkout.SessionCreateParams.Mode.SUBSCRIPTION)
                .setCustomer(r.customerId())
                .setClientReferenceId(r.clientReferenceId())
                .addLineItem(com.stripe.param.checkout.SessionCreateParams.LineItem.builder()
                        .setPrice(r.priceId())
                        .setQuantity(1L)
                        .build())
                .putAllMetadata(r.metadata())
                .setSubscriptionData(com.stripe.param.checkout.SessionCreateParams.SubscriptionData.builder()
                        .putAllMetadata(r.metadata())
                        .build())
                .setAllowPromotionCodes(r.allowPromotionCodes())
                .setSuccessUrl(r.successUrl())
                .setCancelUrl(r.cancelUrl())
                .build();
        com.stripe.model.checkout.Session s =
                com.stripe.model.checkout.Session.create(params, options(null));
        return new CheckoutSession(s.getId(), s.getUrl());
    }

    @Override
    public String checkoutSessionStatus(String sessionId) throws StripeException {
        return com.stripe.model.checkout.Session.retrieve(sessionId, options(null)).getStatus();
    }

    @Override
    public void expireCheckoutSession(String sessionId) throws StripeException {
        com.stripe.model.checkout.Session.retrieve(sessionId, options(null)).expire(options(null));
    }

    @Override
    public Subscription retrieveSubscription(String subscriptionId) throws StripeException {
        return Subscription.retrieve(subscriptionId, options(null));
    }

    @Override
    public String createPortalSession(String customerId, String returnUrl) throws StripeException {
        com.stripe.param.billingportal.SessionCreateParams.Builder params =
                com.stripe.param.billingportal.SessionCreateParams.builder().setCustomer(customerId);
        if (returnUrl != null && !returnUrl.isBlank()) {
            params.setReturnUrl(returnUrl);
        }
        return com.stripe.model.billingportal.Session.create(params.build(), options(null)).getUrl();
    }

    @Override
    public Event parseWebhookEvent(String payload, String signatureHeader) throws SignatureVerificationException {
        return Webhook.constructEvent(payload, signatureHeader, props.getStripeWebhookSecret());
    }
}

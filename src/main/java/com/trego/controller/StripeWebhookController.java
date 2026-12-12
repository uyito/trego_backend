package com.trego.controller;

import com.trego.dto.ApiResponse;
import com.trego.service.SubscriptionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Stripe calls this; it is public, and trust comes only from the Stripe-Signature header,
 * which SubscriptionService verifies against STRIPE_WEBHOOK_SECRET. The body is read as the
 * raw string because the signature covers the exact bytes Stripe sent.
 */
@RestController
public class StripeWebhookController {

    private final SubscriptionService subscriptionService;

    public StripeWebhookController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @PostMapping(value = "/billing/webhook", consumes = "application/json")
    public ResponseEntity<ApiResponse<Map<String, String>>> webhook(
            @RequestBody String payload,
            @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
        SubscriptionService.WebhookOutcome outcome = subscriptionService.handleWebhook(payload, signature);
        return ResponseEntity.ok(ApiResponse.success("Webhook received", Map.of("outcome", outcome.name())));
    }
}

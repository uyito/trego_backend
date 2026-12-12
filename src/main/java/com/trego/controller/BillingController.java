package com.trego.controller;

import com.trego.dto.ApiResponse;
import com.trego.dto.billing.CheckoutRequest;
import com.trego.dto.billing.CheckoutSessionDto;
import com.trego.dto.billing.PlanDto;
import com.trego.dto.billing.PortalRequest;
import com.trego.dto.billing.PortalSessionDto;
import com.trego.dto.billing.SubscriptionStatusDto;
import com.trego.security.FirebaseUserPrincipal;
import com.trego.service.SubscriptionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/billing")
public class BillingController {

    private final SubscriptionService subscriptionService;

    public BillingController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<List<PlanDto>>> plans() {
        return ResponseEntity.ok(ApiResponse.success("Plans retrieved", subscriptionService.listPlans()));
    }

    @PostMapping("/checkout")
    public ResponseEntity<ApiResponse<CheckoutSessionDto>> checkout(
            @RequestBody(required = false) CheckoutRequest request,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        CheckoutRequest body = request == null ? new CheckoutRequest() : request;
        CheckoutSessionDto session = subscriptionService.startCheckout(principal.getUser(), body.getPlan(), body.getClubId());
        return ResponseEntity.ok(ApiResponse.success("Checkout session created", session));
    }

    @PostMapping("/portal")
    public ResponseEntity<ApiResponse<PortalSessionDto>> portal(
            @RequestBody(required = false) PortalRequest request,
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String clubId = request == null ? null : request.getClubId();
        return ResponseEntity.ok(ApiResponse.success("Billing portal session created",
                subscriptionService.openPortal(principal.getUser(), clubId)));
    }

    @GetMapping("/subscription")
    public ResponseEntity<ApiResponse<SubscriptionStatusDto>> subscription(
            @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(ApiResponse.success("Subscription status retrieved",
                subscriptionService.getStatus(principal.getUser())));
    }
}

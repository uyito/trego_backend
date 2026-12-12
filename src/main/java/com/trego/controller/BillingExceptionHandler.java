package com.trego.controller;

import com.trego.dto.ApiResponse;
import com.trego.service.BillingException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns BillingException into the standard error envelope for the billing and club endpoints. */
@RestControllerAdvice(assignableTypes = {BillingController.class, StripeWebhookController.class, ClubController.class})
public class BillingExceptionHandler {

    @ExceptionHandler(BillingException.class)
    public ResponseEntity<ApiResponse<Void>> handle(BillingException e) {
        return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage(), e.getCode()));
    }
}

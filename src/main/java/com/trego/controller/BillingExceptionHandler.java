package com.trego.controller;

import com.trego.dto.ApiResponse;
import com.trego.service.BillingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Every error from the billing, webhook and club endpoints comes back in the standard
 * ApiResponse envelope, including bad request bodies and storage failures.
 */
@RestControllerAdvice(assignableTypes = {BillingController.class, StripeWebhookController.class, ClubController.class})
public class BillingExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(BillingExceptionHandler.class);

    @ExceptionHandler(BillingException.class)
    public ResponseEntity<ApiResponse<Void>> handle(BillingException e) {
        return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage(), e.getCode()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(ApiResponse.error("Request body is not valid JSON", "INVALID_REQUEST"));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> mediaType(HttpMediaTypeNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResponse.error("Content-Type must be application/json", "UNSUPPORTED_MEDIA_TYPE"));
    }

    /** The Firestore repositories wrap storage failures in IllegalStateException. */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<Void>> storage(IllegalStateException e) {
        logger.error("Billing storage failure", e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error("Storage is unavailable, try again", "FB_003"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> unexpected(Exception e) {
        if (e instanceof ErrorResponse framework) {
            // Spring MVC errors (bad path variable, missing parameter...) keep their own status.
            return ResponseEntity.status(framework.getStatusCode())
                    .body(ApiResponse.error("Request could not be processed", "INVALID_REQUEST"));
        }
        logger.error("Unexpected billing error", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Something went wrong", "SERVER_ERROR"));
    }
}

package com.trego.service;

import org.springframework.http.HttpStatus;

/** A challenge request that cannot be served; carries the HTTP status and API error code to return. */
public class ChallengeException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ChallengeException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}

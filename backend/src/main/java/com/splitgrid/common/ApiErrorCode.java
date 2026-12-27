package com.splitgrid.common;

import org.springframework.http.HttpStatus;

public enum ApiErrorCode {
    INVALID_INPUT(HttpStatus.BAD_REQUEST, false),
    KEY_REQUIRED(HttpStatus.BAD_REQUEST, false),
    AUTH_REQUIRED(HttpStatus.UNAUTHORIZED, false),
    FORBIDDEN(HttpStatus.FORBIDDEN, false),
    NOT_FOUND(HttpStatus.NOT_FOUND, false),
    OPERATION_NOT_VISIBLE(HttpStatus.NOT_FOUND, true),
    KEY_REUSED(HttpStatus.CONFLICT, false),
    STATE_CONFLICT(HttpStatus.CONFLICT, false),
    INSUFFICIENT_FUNDS(HttpStatus.CONFLICT, false),
    PROOF_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, false),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, true),
    RETRY_LATER(HttpStatus.SERVICE_UNAVAILABLE, true),
    UNKNOWN_OUTCOME(HttpStatus.SERVICE_UNAVAILABLE, true),
    REPORT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, true),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, false);

    private final HttpStatus status;
    private final boolean retryable;

    ApiErrorCode(HttpStatus status, boolean retryable) {
        this.status = status;
        this.retryable = retryable;
    }

    public HttpStatus status() {
        return status;
    }

    public boolean retryable() {
        return retryable;
    }
}

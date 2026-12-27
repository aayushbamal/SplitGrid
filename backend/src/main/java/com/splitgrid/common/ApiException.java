package com.splitgrid.common;

import java.util.UUID;

public class ApiException extends RuntimeException {

    private final ApiErrorCode code;
    private final UUID operationId;
    private final Integer retryAfterSeconds;

    public ApiException(ApiErrorCode code, String message) {
        this(code, message, null, null, null);
    }

    public ApiException(ApiErrorCode code, String message, UUID operationId) {
        this(code, message, operationId, null, null);
    }

    public ApiException(ApiErrorCode code, String message, UUID operationId, Integer retryAfterSeconds, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.operationId = operationId;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public ApiErrorCode code() {
        return code;
    }

    public UUID operationId() {
        return operationId;
    }

    public Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }
}

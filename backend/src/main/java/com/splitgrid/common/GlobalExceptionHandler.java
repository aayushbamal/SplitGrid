package com.splitgrid.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException ex, HttpServletRequest req) {
        UUID reqId = requestId(req);
        ResponseEntity.BodyBuilder builder = ResponseEntity
            .status(ex.code().status())
            .contentType(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.CACHE_CONTROL, "no-store");
        if (ex.retryAfterSeconds() != null && ex.retryAfterSeconds() > 0) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()));
        }
        return builder.body(new ErrorResponse(
            ex.code().name(),
            ex.getMessage(),
            reqId,
            ex.operationId(),
            ex.code().retryable()
        ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String msg = fieldError != null
            ? "Invalid field: " + fieldError.getField()
            : "Request validation failed.";
        return build(ApiErrorCode.INVALID_INPUT, msg, requestId(req), null);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraint(ConstraintViolationException ex, HttpServletRequest req) {
        return build(ApiErrorCode.INVALID_INPUT, "Request parameter validation failed.", requestId(req), null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest req) {
        // Never echo raw JSON body or token contents in error messages.
        return build(
            ApiErrorCode.INVALID_INPUT,
            "Malformed JSON body, unknown field, duplicate key, or non-integer amount.",
            requestId(req),
            null
        );
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(MissingRequestHeaderException ex, HttpServletRequest req) {
        if ("Idempotency-Key".equalsIgnoreCase(ex.getHeaderName())) {
            return build(ApiErrorCode.KEY_REQUIRED, "Idempotency-Key header (UUID v4) is required.", requestId(req), null);
        }
        return build(ApiErrorCode.INVALID_INPUT, "Missing required header.", requestId(req), null);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        return build(ApiErrorCode.INVALID_INPUT, "Invalid parameter format.", requestId(req), null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest req) {
        return build(ApiErrorCode.INVALID_INPUT, "Content-Type must be application/json.", requestId(req), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex, HttpServletRequest req) {
        return build(ApiErrorCode.NOT_FOUND, "Resource not found.", requestId(req), null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        return build(ApiErrorCode.INVALID_INPUT, "Method not supported for this route.", requestId(req), null);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> handleAuth(AuthenticationException ex, HttpServletRequest req) {
        return build(ApiErrorCode.AUTH_REQUIRED, "Authentication required.", requestId(req), null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleDenied(AccessDeniedException ex, HttpServletRequest req) {
        return build(ApiErrorCode.FORBIDDEN, "Access denied for this role.", requestId(req), null);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> handleDataAccess(DataAccessException ex, HttpServletRequest req) {
        log.warn("database_error type={}", ex.getClass().getSimpleName());
        return build(ApiErrorCode.RETRY_LATER, "Database temporarily unavailable. Check pending operations before retrying.", requestId(req), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest req) {
        UUID reqId = requestId(req);
        log.error("internal_error requestId={} type={}", reqId, ex.getClass().getSimpleName());
        return build(ApiErrorCode.INTERNAL_ERROR, "Internal server error. Reference requestId for diagnosis.", reqId, null);
    }

    private ResponseEntity<ErrorResponse> build(ApiErrorCode code, String msg, UUID reqId, UUID opId) {
        return ResponseEntity
            .status(code.status())
            .contentType(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(new ErrorResponse(code.name(), msg, reqId, opId, code.retryable()));
    }

    public static UUID requestId(HttpServletRequest req) {
        Object attr = req.getAttribute(RequestFilter.REQUEST_ID_ATTR);
        if (attr instanceof UUID uuid) {
            return uuid;
        }
        return UUID.randomUUID();
    }
}

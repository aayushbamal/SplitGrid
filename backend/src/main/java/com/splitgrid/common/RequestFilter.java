package com.splitgrid.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Generates X-Request-Id per HTTP attempt, enforces Cache-Control: no-store,
 * enforces the 32 KiB request body cap, and emits sanitized request logs.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String REQUEST_ID_ATTR = "splitgrid.requestId";
    public static final int MAX_BODY_BYTES = 32 * 1024; // 32 KiB per API_SPECIFICATION.md

    private static final Logger log = LoggerFactory.getLogger(RequestFilter.class);
    private final ObjectMapper objectMapper;

    public RequestFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        UUID requestId = UUID.randomUUID();
        long startNanos = System.nanoTime();
        request.setAttribute(REQUEST_ID_ATTR, requestId);
        response.setHeader(REQUEST_ID_HEADER, requestId.toString());
        if (request.getRequestURI().startsWith("/api/")) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader("Pragma", "no-cache");
        }

        MDC.put("requestId", requestId.toString());
        String opHeader = request.getHeader("Idempotency-Key");
        if (UuidUtils.tryParseUuidV4(opHeader).isPresent()) {
            MDC.put("operationId", opHeader);
        }

        try {
            HttpServletRequest effectiveRequest = request;
            if (isBodyMethod(request.getMethod())) {
                long contentLength = request.getContentLengthLong();
                if (contentLength > MAX_BODY_BYTES) {
                    writeTooLargeError(response, requestId);
                    return;
                }
                byte[] body = readBoundedBody(request.getInputStream(), MAX_BODY_BYTES);
                if (body == null) {
                    writeTooLargeError(response, requestId);
                    return;
                }
                effectiveRequest = new CachedBodyRequestWrapper(request, body);
            }
            filterChain.doFilter(effectiveRequest, response);
        } finally {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            if (request.getRequestURI().startsWith("/api/")) {
                log.info(
                    "http method={} path={} status={} durationMs={}",
                    request.getMethod(),
                    sanitizePath(request.getRequestURI()),
                    response.getStatus(),
                    durationMs
                );
            }
            MDC.clear();
        }
    }

    private boolean isBodyMethod(String method) {
        return "POST".equalsIgnoreCase(method)
            || "PUT".equalsIgnoreCase(method)
            || "PATCH".equalsIgnoreCase(method);
    }

    private byte[] readBoundedBody(InputStream in, int maxBytes) throws IOException {
        byte[] buffer = new byte[4096];
        int total = 0;
        byte[] out = new byte[Math.min(1024, maxBytes)];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (total + read > maxBytes) {
                return null;
            }
            if (total + read > out.length) {
                int newSize = Math.min(maxBytes, Math.max(out.length * 2, total + read));
                byte[] grown = new byte[newSize];
                System.arraycopy(out, 0, grown, 0, total);
                out = grown;
            }
            System.arraycopy(buffer, 0, out, total, read);
            total += read;
        }
        byte[] exact = new byte[total];
        System.arraycopy(out, 0, exact, 0, total);
        return exact;
    }

    private void writeTooLargeError(HttpServletResponse response, UUID requestId) throws IOException {
        response.setStatus(ApiErrorCode.INVALID_INPUT.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        ErrorResponse err = new ErrorResponse(
            ApiErrorCode.INVALID_INPUT.name(),
            "Request body exceeds 32 KiB limit.",
            requestId,
            null,
            false
        );
        objectMapper.writeValue(response.getOutputStream(), err);
    }

    private String sanitizePath(String path) {
        // Avoid logging query strings or unexpected control characters
        int q = path.indexOf('?');
        String clean = q >= 0 ? path.substring(0, q) : path;
        return clean.replaceAll("[\\r\\n\\t]", "");
    }

    private static final class CachedBodyRequestWrapper extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequestWrapper(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return bais.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    // Synchronous wrapper
                }

                @Override
                public int read() {
                    return bais.read();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}

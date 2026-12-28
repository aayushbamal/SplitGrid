package com.splitgrid.common;

import com.splitgrid.config.AppProperties;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Bounded per-minute fixed-window rate limiter matching SECURITY.md defaults:
 * login 5/min per account+source, proof 20/min per actor, financial 120/min per actor,
 * courier webhook 60/min per source address.
 */
@Service
public class RateLimiterService {

    private static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_BUCKETS = 10_000;

    private final AppProperties.RateLimitProps props;
    private final Clock clock;
    private final ConcurrentHashMap<String, WindowBucket> buckets = new ConcurrentHashMap<>();

    public RateLimiterService(AppProperties props, Clock clock) {
        this.props = props.rateLimit();
        this.clock = clock;
    }

    public void checkLoginAllowed(String normalizedEmail, String remoteAddr) {
        String key = "login:" + normalizedEmail + ":" + (remoteAddr == null ? "unknown" : remoteAddr);
        enforce(key, props.loginPerMinute());
    }

    public void checkProofAllowed(String actorId) {
        enforce("proof:" + actorId, props.proofPerMinute());
    }

    public void checkFinancialAllowed(String actorId) {
        enforce("fin:" + actorId, props.financialPerMinute());
    }

    public void checkWebhookAllowed(String remoteAddr) {
        enforce("webhook:" + (remoteAddr == null ? "unknown" : remoteAddr), props.webhookPerMinute());
    }

    private void enforce(String key, int maxPerMinute) {
        if (maxPerMinute <= 0) {
            return;
        }
        long now = clock.millis();
        long windowStart = (now / WINDOW_MILLIS) * WINDOW_MILLIS;

        if (buckets.size() > MAX_BUCKETS) {
            buckets.entrySet().removeIf(e -> e.getValue().windowStart < windowStart - WINDOW_MILLIS);
        }

        WindowBucket bucket = buckets.compute(key, (k, existing) -> {
            if (existing == null || existing.windowStart != windowStart) {
                return new WindowBucket(windowStart, 1);
            }
            return new WindowBucket(windowStart, existing.count + 1);
        });

        if (bucket.count > maxPerMinute) {
            long retryAfterSec = Math.max(1L, ((windowStart + WINDOW_MILLIS) - now + 999L) / 1000L);
            throw new ApiException(
                ApiErrorCode.RATE_LIMITED,
                "Rate limit exceeded. Respect Retry-After and retain your operation key.",
                null,
                (int) retryAfterSec,
                null
            );
        }
    }

    private record WindowBucket(long windowStart, int count) {}
}

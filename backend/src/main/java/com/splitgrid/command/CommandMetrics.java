package com.splitgrid.command;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!migrate & !seed")
public class CommandMetrics {

    private final Counter retriesCounter;
    private final Counter replaysCounter;
    private final Counter unknownOutcomesCounter;
    private final Timer commandTimer;

    private final AtomicLong retries = new AtomicLong();
    private final AtomicLong replays = new AtomicLong();
    private final AtomicLong unknownOutcomes = new AtomicLong();
    private final AtomicInteger reconciliationViolations = new AtomicInteger(-1);

    public CommandMetrics(MeterRegistry registry) {
        this.retriesCounter = Counter.builder("splitgrid.command.retries")
            .description("Total transaction retry attempts on known abort")
            .register(registry);
        this.replaysCounter = Counter.builder("splitgrid.command.replays")
            .description("Total idempotency key replays served from stored receipts")
            .register(registry);
        this.unknownOutcomesCounter = Counter.builder("splitgrid.command.unknown_outcomes")
            .description("Total uncertain commit or lost-response outcomes observed")
            .register(registry);
        this.commandTimer = Timer.builder("splitgrid.command.duration")
            .description("End-to-end command runner latency")
            .publishPercentileHistogram(true)
            .register(registry);
        registry.gauge("splitgrid.reconciliation.violations", reconciliationViolations);
    }

    public void recordRetry() {
        retries.incrementAndGet();
        retriesCounter.increment();
    }

    public void recordReplay() {
        replays.incrementAndGet();
        replaysCounter.increment();
    }

    public void recordUnknownOutcome() {
        unknownOutcomes.incrementAndGet();
        unknownOutcomesCounter.increment();
    }

    public void recordDurationNanos(long durationNanos) {
        commandTimer.record(Math.max(0L, durationNanos), TimeUnit.NANOSECONDS);
    }

    public void setReconciliationViolations(int count) {
        reconciliationViolations.set(count);
    }

    public long retries() {
        return retries.get();
    }

    public long replays() {
        return replays.get();
    }

    public long unknownOutcomes() {
        return unknownOutcomes.get();
    }
}

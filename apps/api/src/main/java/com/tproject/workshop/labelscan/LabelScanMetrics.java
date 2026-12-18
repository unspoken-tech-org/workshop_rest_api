package com.tproject.workshop.labelscan;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Micrometer telemetry of the label scan endpoints and retention. Tags use only closed vocabularies
 * (operation, HTTP status, retention kind): never scan ids, customer data, images or extracted
 * text.
 */
@Component
public class LabelScanMetrics {

    static final String REQUESTS = "workshop.label_scan.requests";
    static final String DURATION = "workshop.label_scan.duration";
    static final String RETENTION_REMOVED = "workshop.label_scan.retention.removed";
    static final String RETENTION_FAILED = "workshop.label_scan.retention.failed";

    public static final String OPERATION_CREATE = "create";
    public static final String OPERATION_SAMPLE = "sample";

    private final MeterRegistry registry;

    public LabelScanMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** One request outcome with its HTTP status and total latency. Never throws. */
    public void request(String operation, int status, Duration latency) {
        try {
            Counter.builder(REQUESTS)
                    .tag("operation", operation)
                    .tag("status", Integer.toString(status))
                    .register(registry)
                    .increment();
            Timer.builder(DURATION)
                    .tag("operation", operation)
                    .tag("status", Integer.toString(status))
                    .register(registry)
                    .record(latency);
        } catch (RuntimeException e) {
            // Telemetry must never change the outcome of the request.
        }
    }

    /** Rows/objects removed by the retention job ({@code kind}: scan or sample). */
    public void retentionRemoved(String kind, int count) {
        if (count > 0) {
            Counter.builder(RETENTION_REMOVED)
                    .tag("kind", kind)
                    .register(registry)
                    .increment(count);
        }
    }

    public void retentionFailed(String kind) {
        Counter.builder(RETENTION_FAILED).tag("kind", kind).register(registry).increment();
    }
}

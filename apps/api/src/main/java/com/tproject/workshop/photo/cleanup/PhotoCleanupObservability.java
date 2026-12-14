package com.tproject.workshop.photo.cleanup;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Metrics of the daily photo cleanup. The only tag is the closed {@link Reason} vocabulary, so no
 * storage key, order id or provider detail ever reaches a metric.
 */
@Component
public class PhotoCleanupObservability {

    static final String REMOVED_METRIC = "workshop.photos.cleanup.removed";
    static final String FAILED_METRIC = "workshop.photos.cleanup.failed";

    private final MeterRegistry meterRegistry;

    public PhotoCleanupObservability(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /** Both objects are gone (or were already missing) and the row was deleted. */
    public void removed(Reason reason) {
        counter(REMOVED_METRIC, reason).increment();
    }

    /** The storage failed for the photo; its row is kept and the next run retries. */
    public void failed(Reason reason) {
        counter(FAILED_METRIC, reason).increment();
    }

    private Counter counter(String name, Reason reason) {
        return Counter.builder(name).tag("reason", reason.value()).register(meterRegistry);
    }

    /** Why a photo is eligible for removal. */
    public enum Reason {
        PENDING_EXPIRED("pending_expired"),
        RETENTION("retention");

        private final String value;

        Reason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}

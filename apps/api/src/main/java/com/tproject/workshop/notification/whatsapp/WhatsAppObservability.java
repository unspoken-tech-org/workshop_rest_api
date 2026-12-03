package com.tproject.workshop.notification.whatsapp;

import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.events.observability.ObservabilityEventCatalog;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * Business telemetry of the automatic WhatsApp notifications.
 *
 * <p>Every tag and attribute comes from a closed vocabulary, so a phone number, a customer name or
 * the message text can never reach a metric or an event. Delivery outcomes are decided outside a
 * transaction, so they are written immediately instead of waiting for a commit.
 */
@Component
public class WhatsAppObservability {

    static final String NOTIFICATIONS_SENT_METRIC = "workshop.whatsapp.notifications.sent";
    static final String NOTIFICATIONS_FAILED_METRIC = "workshop.whatsapp.notifications.failed";
    static final String NOTIFICATIONS_SKIPPED_METRIC = "workshop.whatsapp.notifications.skipped";
    static final String SESSION_UP_METRIC = "workshop.whatsapp.session.up";

    private final ObservabilityEventRecorder eventRecorder;
    private final MeterRegistry meterRegistry;
    private final AtomicInteger sessionUp = new AtomicInteger();

    public WhatsAppObservability(
            ObservabilityEventRecorder eventRecorder,
            MeterRegistry meterRegistry,
            WhatsAppNotificationProperties properties) {
        this.eventRecorder = eventRecorder;
        this.meterRegistry = meterRegistry;
        // Without WAHA there is no session: the gauge stays absent so QA/local never alert on it.
        if (properties.usesWaha()) {
            Gauge.builder(SESSION_UP_METRIC, sessionUp, AtomicInteger::get)
                    .description("1 while the WAHA session is connected, 0 otherwise")
                    .strongReference(true)
                    .register(meterRegistry);
        }
    }

    /** The provider accepted the message. */
    public void notificationSent(
            NotificationTemplateKey template, DeliveryOrigin origin, String provider) {
        counter(
                        NOTIFICATIONS_SENT_METRIC,
                        "template",
                        templateOf(template),
                        "origin",
                        origin.value(),
                        "provider",
                        providerOf(provider))
                .increment();
        eventRecorder.recordImmediately(
                ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SENT,
                Map.of(
                        "notification.template", templateOf(template),
                        "delivery.origin", origin.value(),
                        "provider", providerOf(provider)));
    }

    /** The provider refused or the customer could not be reached. */
    public void notificationFailed(
            NotificationTemplateKey template,
            DeliveryOrigin origin,
            String provider,
            FailureClass failureClass) {
        counter(
                        NOTIFICATIONS_FAILED_METRIC,
                        "template",
                        templateOf(template),
                        "origin",
                        origin.value(),
                        "provider",
                        providerOf(provider),
                        "failure_class",
                        failureClass.value())
                .increment();
        eventRecorder.recordImmediately(
                ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_FAILED,
                Map.of(
                        "notification.template", templateOf(template),
                        "delivery.origin", origin.value(),
                        "provider", providerOf(provider),
                        "failure.class", failureClass.value()));
    }

    /** Nothing was sent: unknown order, disabled template or no rendered text. */
    public void notificationSkipped(NotificationTemplateKey template, SkipReason reason) {
        counter(
                        NOTIFICATIONS_SKIPPED_METRIC,
                        "template",
                        templateOf(template),
                        "reason",
                        reason.value())
                .increment();
        eventRecorder.recordImmediately(
                ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SKIPPED,
                Map.of("notification.template", templateOf(template), "reason", reason.value()));
    }

    /** A transition between two observed session states; {@code previous} starts as unknown. */
    public void sessionStateChanged(SessionState previous, SessionState state) {
        eventRecorder.recordImmediately(
                ObservabilityEventCatalog.WHATSAPP_SESSION_CHANGED,
                Map.of(
                        "state", state.value(),
                        "previous", previous.value(),
                        "provider", WhatsAppNotificationProperties.WAHA));
    }

    /**
     * Updates the session gauge; a no-op when WAHA is disabled and the gauge was not registered.
     */
    public void sessionUp(boolean connected) {
        sessionUp.set(connected ? 1 : 0);
    }

    private Counter counter(String name, String... tags) {
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    private static String templateOf(NotificationTemplateKey template) {
        return Optional.ofNullable(template)
                .map(key -> key.name().toLowerCase(Locale.ROOT))
                .orElse("unknown");
    }

    private static String providerOf(String provider) {
        return switch (Optional.ofNullable(provider).orElse("").trim().toLowerCase(Locale.ROOT)) {
            case WhatsAppNotificationProperties.WAHA -> WhatsAppNotificationProperties.WAHA;
            case "noop" -> "noop";
            default -> "other";
        };
    }

    /** Where the notification text came from. */
    public enum DeliveryOrigin {
        TEMPLATE("template"),
        CUSTOM("custom");

        private final String value;

        DeliveryOrigin(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        /** A blank custom message falls back to the template, like {@code prepare} does. */
        public static DeliveryOrigin of(String customMessage) {
            return customMessage == null || customMessage.isBlank() ? TEMPLATE : CUSTOM;
        }
    }

    /** Why the delivery failed; an exception is never serialized into the event. */
    public enum FailureClass {
        MISSING_PHONE("missing_phone"),
        DELIVERY_REJECTED("delivery_rejected"),
        UNEXPECTED("unexpected");

        private final String value;

        FailureClass(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static FailureClass of(RuntimeException failure) {
            return failure instanceof WhatsAppDeliveryException ? DELIVERY_REJECTED : UNEXPECTED;
        }
    }

    /** Why nothing was sent. */
    public enum SkipReason {
        ORDER_NOT_FOUND("order_not_found"),
        TEMPLATE_DISABLED("template_disabled"),
        EMPTY_TEXT("empty_text");

        private final String value;

        SkipReason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /** Closed vocabulary of the WAHA session states exposed to metrics and events. */
    public enum SessionState {
        WORKING("working"),
        SCAN_QR_CODE("scan_qr_code"),
        STARTING("starting"),
        FAILED("failed"),
        STOPPED("stopped"),
        UNAVAILABLE("unavailable"),
        UNKNOWN("unknown");

        private final String value;

        SessionState(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        /** Provider statuses are free text; anything outside the known set becomes unknown. */
        public static SessionState of(String providerStatus) {
            String normalized =
                    Optional.ofNullable(providerStatus)
                            .map(status -> status.trim().toUpperCase(Locale.ROOT))
                            .orElse("");
            return switch (normalized) {
                case "WORKING" -> WORKING;
                case "SCAN_QR_CODE" -> SCAN_QR_CODE;
                case "STARTING" -> STARTING;
                case "FAILED" -> FAILED;
                case "STOPPED" -> STOPPED;
                case "UNAVAILABLE" -> UNAVAILABLE;
                default -> UNKNOWN;
            };
        }
    }
}

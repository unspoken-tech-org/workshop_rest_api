package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.events.observability.ObservabilityEventCatalog;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.DeliveryOrigin;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.FailureClass;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.SessionState;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.SkipReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WhatsAppObservabilityTest {

    private static final NotificationTemplateKey READY =
            NotificationTemplateKey.SERVICE_ORDER_READY;

    private final ObservabilityEventRecorder recorder = mock(ObservabilityEventRecorder.class);
    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();

    private WhatsAppObservability observability(boolean usesWaha) {
        return new WhatsAppObservability(
                recorder,
                meterRegistry,
                new WhatsAppNotificationProperties(
                        usesWaha, usesWaha ? "waha" : "noop", null, null, List.of()));
    }

    private Counter counter(String name, String... tags) {
        return meterRegistry.get(name).tags(tags).counter();
    }

    @Test
    void shouldEmitSentEventAndCounter_whenNotificationIsSent() {
        observability(true).notificationSent(READY, DeliveryOrigin.TEMPLATE, "waha");

        verify(recorder)
                .recordImmediately(
                        ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SENT,
                        Map.of(
                                "notification.template",
                                "service_order_ready",
                                "delivery.origin",
                                "template",
                                "provider",
                                "waha"));
        assertThat(
                        counter(
                                        WhatsAppObservability.NOTIFICATIONS_SENT_METRIC,
                                        "template",
                                        "service_order_ready",
                                        "origin",
                                        "template",
                                        "provider",
                                        "waha")
                                .count())
                .isEqualTo(1);
    }

    @Test
    void shouldEmitFailedEventAndCounter_whenNotificationFails() {
        observability(true)
                .notificationFailed(
                        READY, DeliveryOrigin.CUSTOM, "waha", FailureClass.DELIVERY_REJECTED);

        verify(recorder)
                .recordImmediately(
                        ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_FAILED,
                        Map.of(
                                "notification.template",
                                "service_order_ready",
                                "delivery.origin",
                                "custom",
                                "provider",
                                "waha",
                                "failure.class",
                                "delivery_rejected"));
        assertThat(
                        counter(
                                        WhatsAppObservability.NOTIFICATIONS_FAILED_METRIC,
                                        "template",
                                        "service_order_ready",
                                        "origin",
                                        "custom",
                                        "provider",
                                        "waha",
                                        "failure_class",
                                        "delivery_rejected")
                                .count())
                .isEqualTo(1);
    }

    @Test
    void shouldEmitSkippedEventAndCounter_whenNothingIsSent() {
        observability(true).notificationSkipped(READY, SkipReason.TEMPLATE_DISABLED);

        verify(recorder)
                .recordImmediately(
                        ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SKIPPED,
                        Map.of(
                                "notification.template",
                                "service_order_ready",
                                "reason",
                                "template_disabled"));
        assertThat(
                        counter(
                                        WhatsAppObservability.NOTIFICATIONS_SKIPPED_METRIC,
                                        "template",
                                        "service_order_ready",
                                        "reason",
                                        "template_disabled")
                                .count())
                .isEqualTo(1);
    }

    @Test
    void shouldEmitSessionChangedEvent_whenTheStateTransitionIsObserved() {
        observability(true).sessionStateChanged(SessionState.SCAN_QR_CODE, SessionState.WORKING);

        verify(recorder)
                .recordImmediately(
                        ObservabilityEventCatalog.WHATSAPP_SESSION_CHANGED,
                        Map.of("state", "working", "previous", "scan_qr_code", "provider", "waha"));
    }

    @Test
    void shouldKeepOnlyClosedVocabularyTags_inTheNotificationMetrics() {
        WhatsAppObservability observability = observability(true);

        observability.notificationSent(READY, DeliveryOrigin.TEMPLATE, "waha");
        observability.notificationFailed(
                READY, DeliveryOrigin.TEMPLATE, "waha", FailureClass.MISSING_PHONE);

        assertThat(
                        meterRegistry
                                .get(WhatsAppObservability.NOTIFICATIONS_SENT_METRIC)
                                .counter()
                                .getId()
                                .getTags())
                .extracting("key")
                .containsExactlyInAnyOrder("template", "origin", "provider");
        assertThat(
                        meterRegistry
                                .get(WhatsAppObservability.NOTIFICATIONS_FAILED_METRIC)
                                .counter()
                                .getId()
                                .getTags())
                .extracting("key")
                .containsExactlyInAnyOrder("template", "origin", "provider", "failure_class");
    }

    @Test
    void shouldNormalizeUnknownProviderToOther_insteadOfCreatingANewTag() {
        observability(true).notificationSent(READY, DeliveryOrigin.TEMPLATE, "evolution");

        verify(recorder)
                .recordImmediately(
                        ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SENT,
                        Map.of(
                                "notification.template",
                                "service_order_ready",
                                "delivery.origin",
                                "template",
                                "provider",
                                "other"));
    }

    @Test
    void shouldUseUnknownTemplate_whenTheKeyIsMissing() {
        observability(true).notificationSkipped(null, SkipReason.EMPTY_TEXT);

        verify(recorder)
                .recordImmediately(
                        ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SKIPPED,
                        Map.of("notification.template", "unknown", "reason", "empty_text"));
    }

    @Test
    void shouldRegisterSessionGaugeOnlyWhenWahaIsUsed() {
        observability(true);
        assertThat(meterRegistry.find(WhatsAppObservability.SESSION_UP_METRIC).gauge()).isNotNull();

        SimpleMeterRegistry otherRegistry = new SimpleMeterRegistry();
        new WhatsAppObservability(
                recorder,
                otherRegistry,
                new WhatsAppNotificationProperties(false, "noop", null, null, List.of()));

        assertThat(otherRegistry.find(WhatsAppObservability.SESSION_UP_METRIC).gauge()).isNull();
    }

    @Test
    void shouldUpdateSessionGauge_whenTheProbeReportsTheState() {
        WhatsAppObservability observability = observability(true);

        observability.sessionUp(true);
        assertThat(meterRegistry.find(WhatsAppObservability.SESSION_UP_METRIC).gauge())
                .extracting(Gauge::value)
                .isEqualTo(1.0);

        observability.sessionUp(false);
        assertThat(meterRegistry.find(WhatsAppObservability.SESSION_UP_METRIC).gauge())
                .extracting(Gauge::value)
                .isEqualTo(0.0);
    }

    @Test
    void shouldNotEmitSessionEvent_whenOnlyTheGaugeIsUpdated() {
        observability(true).sessionUp(true);

        verifyNoInteractions(recorder);
    }

    @Test
    void shouldMapDeliveryOriginFromTheCustomMessage() {
        assertThat(DeliveryOrigin.of(null)).isEqualTo(DeliveryOrigin.TEMPLATE);
        assertThat(DeliveryOrigin.of("   ")).isEqualTo(DeliveryOrigin.TEMPLATE);
        assertThat(DeliveryOrigin.of("Retire hoje")).isEqualTo(DeliveryOrigin.CUSTOM);
    }

    @Test
    void shouldMapRuntimeFailureToAClosedFailureClass() {
        assertThat(FailureClass.of(new WhatsAppDeliveryException("11987654321")))
                .isEqualTo(FailureClass.DELIVERY_REJECTED);
        assertThat(FailureClass.of(new IllegalStateException("11987654321")))
                .isEqualTo(FailureClass.UNEXPECTED);
    }

    @Test
    void shouldMapProviderSessionStatusesToTheClosedVocabulary() {
        assertThat(SessionState.of("WORKING")).isEqualTo(SessionState.WORKING);
        assertThat(SessionState.of(" working ")).isEqualTo(SessionState.WORKING);
        assertThat(SessionState.of("SCAN_QR_CODE")).isEqualTo(SessionState.SCAN_QR_CODE);
        assertThat(SessionState.of("STARTING")).isEqualTo(SessionState.STARTING);
        assertThat(SessionState.of("FAILED")).isEqualTo(SessionState.FAILED);
        assertThat(SessionState.of("STOPPED")).isEqualTo(SessionState.STOPPED);
        assertThat(SessionState.of("UNAVAILABLE")).isEqualTo(SessionState.UNAVAILABLE);
        assertThat(SessionState.of("whatever")).isEqualTo(SessionState.UNKNOWN);
        assertThat(SessionState.of(null)).isEqualTo(SessionState.UNKNOWN);
    }
}

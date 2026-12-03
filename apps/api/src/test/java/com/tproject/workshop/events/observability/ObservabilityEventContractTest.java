package com.tproject.workshop.events.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ObservabilityEventContractTest {

    @Test
    void shouldExposeStableVersionOneCatalog() {
        assertThat(ObservabilityEventCatalog.all()).hasSize(23);
        assertThat(ObservabilityEventCatalog.all())
                .allSatisfy(contract -> {
                    assertThat(contract.version())
                            .isEqualTo(ObservabilityEventCatalog.CATALOG_VERSION);
                    assertThat(contract.name()).startsWith("workshop.");
                    assertThat(contract.allowedAttributes())
                            .containsAll(contract.requiredAttributes());
                });
        assertThat(ObservabilityEventCatalog.require("workshop.payment.created"))
                .isSameAs(ObservabilityEventCatalog.PAYMENT_CREATED);
    }

    @Test
    void shouldCloseTheVocabularyOfEveryCatalogAttribute() {
        assertThat(ObservabilityEventCatalog.all())
                .flatMap(ObservabilityEventContract::allowedAttributes)
                .allSatisfy(name ->
                        assertThat(ObservabilityEventValidator.hasClosedVocabulary(name))
                                .as("closed vocabulary for %s", name)
                                .isTrue());
    }

    @Test
    void shouldKeepApplicationEventsAtWarnOrBelow() {
        assertThat(ObservabilityEventCatalog.all())
                .filteredOn(contract -> contract.severity() == EventSeverity.ERROR)
                .containsExactly(ObservabilityEventCatalog.BACKUP_FAILED);
    }

    @Test
    void shouldNotCarryResultOnPostCommitDomainFacts() {
        assertThat(ObservabilityEventCatalog.all())
                .filteredOn(contract -> !contract.name().startsWith("workshop.deployment."))
                .allSatisfy(contract ->
                        assertThat(contract.allowedAttributes()).doesNotContain("result"));
    }

    @Test
    void shouldCreateImmutableValidatedEvent() {
        Map<String, String> attributes =
                new HashMap<>(
                        Map.of(
                                "actor.role", "admin",
                                "device.urgency", "normal"));

        ObservabilityEvent event =
                ObservabilityEvent.of(
                        "workshop.device.created",
                        Instant.parse("2026-09-06T12:00:00Z"),
                        attributes);
        attributes.put("device.urgency", "urgent");

        assertThat(event.name()).isEqualTo("workshop.device.created");
        assertThat(event.version()).isEqualTo(1);
        assertThat(event.severity()).isEqualTo(EventSeverity.INFO);
        assertThat(event.attributes()).containsEntry("device.urgency", "normal");
        assertThatThrownBy(() -> event.attributes().put("device.urgency", "urgent"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void shouldAcceptOptionalClientPlatform() {
        ObservabilityEvent event =
                ObservabilityEvent.of(
                        "workshop.device.created",
                        Instant.now(),
                        Map.of(
                                "actor.role",
                                "service",
                                "device.urgency",
                                "urgent",
                                "client.platform",
                                "desktop"));

        assertThat(event.attributes()).containsEntry("client.platform", "desktop");
    }

    @Test
    void shouldAllowBoundedEnumValuesWithUnderscores() {
        ObservabilityEvent event =
                ObservabilityEvent.of(
                        "workshop.device.status_changed",
                        Instant.now(),
                        Map.of(
                                "status.previous", "EM_ANDAMENTO",
                                "status.new", "NAO_APROVADO",
                                "change.origin", "status",
                                "actor.role", "ADMIN"));

        assertThat(event.attributes()).containsEntry("status.new", "NAO_APROVADO");
    }

    @Test
    void shouldAcceptOnlyReleaseVersionsOrCommitShas() {
        Map<String, String> attributes =
                new HashMap<>(
                        Map.of(
                                "deploy.service", "api",
                                "deploy.environment", "production",
                                "result", "ok"));

        attributes.put("deployment.version", "v1.23.0");
        assertThat(
                        ObservabilityEvent.of(
                                        "workshop.deployment.completed", Instant.now(), attributes)
                                .attributes())
                .containsEntry("deployment.version", "v1.23.0");

        attributes.put("deployment.version", "7364274");
        assertThat(
                        ObservabilityEvent.of(
                                        "workshop.deployment.completed", Instant.now(), attributes)
                                .attributes())
                .containsEntry("deployment.version", "7364274");

        attributes.put("deployment.version", "latest");
        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.deployment.completed", Instant.now(), attributes))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectMissingUnknownAndSensitiveAttributes() {
        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.device.created",
                                Instant.now(),
                                Map.of("actor.role", "admin")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.device.created",
                                Instant.now(),
                                Map.of(
                                        "actor.role", "admin",
                                        "device.urgency", "normal",
                                        "email", "customer@example.com")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                        ObservabilityEventValidator.validate(
                                ObservabilityEventCatalog.DEVICE_CREATED,
                                Map.of(
                                        "actor.role", "admin",
                                        "device.urgency", "normal",
                                        "device_id", "123")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectPersonalDataAndSecretsInClosedAttributes() {
        for (String value :
                new String[] {
                    "12345678909",
                    "11987654321",
                    "sk_desktop_abcdef0123456789",
                    "customer-name",
                    "x".repeat(65)
                }) {
            assertThatThrownBy(() ->
                            ObservabilityEvent.of(
                                    "workshop.api_key.revoked",
                                    Instant.now(),
                                    Map.of("actor.role", "admin", "scope", value)))
                    .as("value %s", value)
                    .isInstanceOf(IllegalArgumentException.class);
        }

        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.payment.created",
                                Instant.now(),
                                Map.of(
                                        "payment.method", "pix",
                                        "payment.category", "servicos",
                                        "payment.value_band", "149.90",
                                        "actor.role", "admin")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectRemovedContracts() {
        for (String name :
                new String[] {
                    "workshop.service_order.created",
                    "workshop.client.sync.failed",
                    "workshop.auth.login.failed",
                    "workshop.customer.created"
                }) {
            assertThatThrownBy(() -> ObservabilityEvent.of(name, Instant.now(), Map.of()))
                    .as("event %s", name)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void shouldExposeWhatsAppContracts() {
        assertThat(ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SENT.severity())
                .isEqualTo(EventSeverity.INFO);
        assertThat(ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_FAILED.severity())
                .isEqualTo(EventSeverity.WARN);
        assertThat(ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SKIPPED.severity())
                .isEqualTo(EventSeverity.INFO);
        assertThat(ObservabilityEventCatalog.WHATSAPP_SESSION_CHANGED.severity())
                .isEqualTo(EventSeverity.INFO);

        assertThat(ObservabilityEventCatalog.require("workshop.whatsapp.notification.sent"))
                .isSameAs(ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SENT);
        assertThat(ObservabilityEventCatalog.require("workshop.whatsapp.notification.failed"))
                .isSameAs(ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_FAILED);
        assertThat(ObservabilityEventCatalog.require("workshop.whatsapp.notification.skipped"))
                .isSameAs(ObservabilityEventCatalog.WHATSAPP_NOTIFICATION_SKIPPED);
        assertThat(ObservabilityEventCatalog.require("workshop.whatsapp.session.changed"))
                .isSameAs(ObservabilityEventCatalog.WHATSAPP_SESSION_CHANGED);
    }

    @Test
    void shouldValidateWhatsAppEventsAgainstClosedVocabulary() {
        assertThat(
                        ObservabilityEvent.of(
                                        "workshop.whatsapp.notification.sent",
                                        Instant.now(),
                                        Map.of(
                                                "notification.template",
                                                "service_order_ready",
                                                "delivery.origin",
                                                "template",
                                                "provider",
                                                "waha"))
                                .attributes())
                .containsEntry("notification.template", "service_order_ready");

        assertThat(
                        ObservabilityEvent.of(
                                        "workshop.whatsapp.notification.failed",
                                        Instant.now(),
                                        Map.of(
                                                "notification.template",
                                                "service_order_created",
                                                "delivery.origin",
                                                "custom",
                                                "failure.class",
                                                "delivery_rejected",
                                                "provider",
                                                "noop"))
                                .attributes())
                .containsEntry("failure.class", "delivery_rejected");

        assertThat(
                        ObservabilityEvent.of(
                                        "workshop.whatsapp.notification.skipped",
                                        Instant.now(),
                                        Map.of(
                                                "notification.template",
                                                "service_order_ready",
                                                "reason",
                                                "template_disabled"))
                                .attributes())
                .containsEntry("reason", "template_disabled");

        assertThat(
                        ObservabilityEvent.of(
                                        "workshop.whatsapp.session.changed",
                                        Instant.now(),
                                        Map.of(
                                                "state",
                                                "WORKING",
                                                "previous",
                                                "SCAN_QR_CODE",
                                                "provider",
                                                "waha"))
                                .attributes())
                .containsEntry("state", "WORKING");
    }

    @Test
    void shouldRejectWhatsAppValuesOutsideTheClosedVocabulary() {
        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.whatsapp.notification.sent",
                                Instant.now(),
                                Map.of(
                                        "notification.template", "11987654321",
                                        "delivery.origin", "template")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.whatsapp.notification.failed",
                                Instant.now(),
                                Map.of(
                                        "notification.template",
                                        "service_order_ready",
                                        "delivery.origin",
                                        "template",
                                        "failure.class",
                                        "WAHA recusou o envio: 11987654321")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.whatsapp.notification.skipped",
                                Instant.now(),
                                Map.of(
                                        "notification.template",
                                        "service_order_ready",
                                        "reason",
                                        "customer_name")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.whatsapp.session.changed",
                                Instant.now(),
                                Map.of("state", "CONNECTED", "previous", "WORKING")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                        ObservabilityEvent.of(
                                "workshop.whatsapp.notification.sent",
                                Instant.now(),
                                Map.of(
                                        "notification.template",
                                        "service_order_ready",
                                        "delivery.origin",
                                        "template",
                                        "provider",
                                        "5511987654321")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

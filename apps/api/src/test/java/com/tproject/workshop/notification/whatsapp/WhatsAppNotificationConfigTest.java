package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class WhatsAppNotificationConfigTest {

    private final WhatsAppNotificationConfig config = new WhatsAppNotificationConfig();

    @Test
    void shouldUseNoopProvider_whenNotificationsAreDisabled() {
        var properties =
                new WhatsAppNotificationProperties(
                        false,
                        "waha",
                        new WhatsAppNotificationProperties.Waha(
                                "http://waha", null, null, null, null),
                        null,
                        List.of());

        assertThat(config.whatsAppNotificationProvider(properties, RestClient.builder()))
                .isInstanceOf(NoopWhatsAppNotificationProvider.class);
    }

    @Test
    void shouldUseNoopSessionGateway_whenNotificationsAreDisabled() {
        var properties =
                new WhatsAppNotificationProperties(
                        false,
                        "waha",
                        new WhatsAppNotificationProperties.Waha(
                                "http://waha", null, null, null, null),
                        null,
                        List.of());

        assertThat(config.whatsAppSessionGateway(properties, RestClient.builder()))
                .isInstanceOf(NoopWhatsAppSessionGateway.class);
    }

    @Test
    void shouldUseWahaSessionGateway_whenEnabledWithWaha() {
        var properties =
                new WhatsAppNotificationProperties(
                        true,
                        "waha",
                        new WhatsAppNotificationProperties.Waha(
                                "http://waha", null, "key", null, null),
                        null,
                        List.of());

        assertThat(config.whatsAppSessionGateway(properties, RestClient.builder()))
                .isInstanceOf(WahaSessionClient.class);
    }

    @Test
    void shouldUseWahaProvider_whenEnabledWithWaha() {
        var properties =
                new WhatsAppNotificationProperties(
                        true,
                        "WAHA",
                        new WhatsAppNotificationProperties.Waha(
                                "http://waha", null, "key", null, null),
                        null,
                        List.of());

        assertThat(config.whatsAppNotificationProvider(properties, RestClient.builder()))
                .isInstanceOf(WahaWhatsAppNotificationProvider.class);
    }

    @Test
    void shouldWrapProviderWithDevGuard_whenRedirectIsConfigured() {
        var properties =
                new WhatsAppNotificationProperties(
                        true,
                        "waha",
                        new WhatsAppNotificationProperties.Waha(
                                "http://waha", null, "key", null, null),
                        "11987654321",
                        List.of());

        assertThat(config.whatsAppNotificationProvider(properties, RestClient.builder()))
                .isInstanceOf(DevGuardWhatsAppNotificationProvider.class);
    }

    @Test
    void shouldWrapProviderWithDevGuard_whenAllowlistIsConfigured() {
        var properties =
                new WhatsAppNotificationProperties(
                        true,
                        "waha",
                        new WhatsAppNotificationProperties.Waha(
                                "http://waha", null, "key", null, null),
                        null,
                        List.of("11987654321"));

        assertThat(config.whatsAppNotificationProvider(properties, RestClient.builder()))
                .isInstanceOf(DevGuardWhatsAppNotificationProvider.class);
    }

    @Test
    void shouldFailFast_whenWahaHasNoBaseUrl() {
        var properties = new WhatsAppNotificationProperties(true, "waha", null, null, List.of());

        assertThatThrownBy(
                        () -> config.whatsAppNotificationProvider(properties, RestClient.builder()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldReportFailure_whenNoopProviderSends() {
        assertThatThrownBy(() -> new NoopWhatsAppNotificationProvider().send("11987654321", "x"))
                .isInstanceOf(WhatsAppDeliveryException.class);
    }
}

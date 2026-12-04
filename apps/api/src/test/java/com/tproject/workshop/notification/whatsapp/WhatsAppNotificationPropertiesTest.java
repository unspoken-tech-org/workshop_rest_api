package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class WhatsAppNotificationPropertiesTest {

    private static final String PREFIX = "workshop.notifications.whatsapp";

    @Test
    void shouldKeepDevGuardDisabled_whenRedirectAndAllowlistAreEmpty() {
        var properties =
                bind(
                        Map.of(
                                PREFIX + ".dev-redirect-to", "",
                                PREFIX + ".dev-allowlist", ""));

        assertThat(properties.devRedirectTo()).isNull();
        assertThat(properties.devAllowlist()).isEmpty();
        assertThat(properties.hasDevGuard()).isFalse();
    }

    @Test
    void shouldSplitAllowlist_whenConfiguredAsCommaSeparatedList() {
        var properties =
                bind(Map.of(PREFIX + ".dev-allowlist", " (11) 98765-4321, 21999998888 , "));

        assertThat(properties.devAllowlist()).containsExactly("(11) 98765-4321", "21999998888");
        assertThat(properties.hasDevGuard()).isTrue();
    }

    private static WhatsAppNotificationProperties bind(Map<String, String> source) {
        return new Binder(new MapConfigurationPropertySource(source))
                .bind(PREFIX, Bindable.of(WhatsAppNotificationProperties.class))
                .get();
    }
}

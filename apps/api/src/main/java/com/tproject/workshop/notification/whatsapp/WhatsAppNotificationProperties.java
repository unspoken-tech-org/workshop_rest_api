package com.tproject.workshop.notification.whatsapp;

import java.time.Duration;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code workshop.notifications.whatsapp.*}. Disabled by default: without {@code enabled=true} and
 * a known {@code provider} the API uses {@link NoopWhatsAppNotificationProvider}, which records
 * every automatic notification as FAILED so the front can offer the manual (wa.me) fallback.
 */
@ConfigurationProperties(prefix = "workshop.notifications.whatsapp")
public record WhatsAppNotificationProperties(boolean enabled, String provider, Waha waha) {

    public static final String WAHA = "waha";

    public WhatsAppNotificationProperties {
        provider = Optional.ofNullable(provider).map(String::trim).orElse("noop");
        waha = Optional.ofNullable(waha).orElseGet(() -> new Waha(null, null, null, null, null));
    }

    public boolean usesWaha() {
        return enabled && WAHA.equalsIgnoreCase(provider);
    }

    /** WAHA Core (NOWEB engine) connection. */
    public record Waha(
            String baseUrl,
            String session,
            String apiKey,
            Duration connectTimeout,
            Duration readTimeout) {

        public Waha {
            session = Optional.ofNullable(session).filter(s -> !s.isBlank()).orElse("default");
            connectTimeout = Optional.ofNullable(connectTimeout).orElse(Duration.ofSeconds(3));
            readTimeout = Optional.ofNullable(readTimeout).orElse(Duration.ofSeconds(10));
        }
    }
}

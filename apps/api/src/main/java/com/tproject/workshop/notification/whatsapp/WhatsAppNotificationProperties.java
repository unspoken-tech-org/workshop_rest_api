package com.tproject.workshop.notification.whatsapp;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code workshop.notifications.whatsapp.*}. Disabled by default: without {@code enabled=true} and
 * a known {@code provider} the API uses {@link NoopWhatsAppNotificationProvider}, which records
 * every automatic notification as FAILED so the front can offer the manual (wa.me) fallback.
 *
 * <p>{@code dev-redirect-to} and {@code dev-allowlist} are an optional safety guard for local/dev
 * environments. Both are empty by default, so production keeps its normal behavior unless someone
 * configures them explicitly. {@code dev-redirect-to} wins over {@code dev-allowlist}.
 */
@ConfigurationProperties(prefix = "workshop.notifications.whatsapp")
public record WhatsAppNotificationProperties(
        boolean enabled,
        String provider,
        Waha waha,
        String devRedirectTo,
        List<String> devAllowlist) {

    public static final String WAHA = "waha";

    public WhatsAppNotificationProperties {
        provider = Optional.ofNullable(provider).map(String::trim).orElse("noop");
        waha = Optional.ofNullable(waha).orElseGet(() -> new Waha(null, null, null, null, null));
        devRedirectTo =
                Optional.ofNullable(devRedirectTo)
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .orElse(null);
        devAllowlist =
                Optional.ofNullable(devAllowlist).stream()
                        .flatMap(List::stream)
                        .filter(value -> value != null && !value.isBlank())
                        .map(String::trim)
                        .toList();
    }

    public boolean usesWaha() {
        return enabled && WAHA.equalsIgnoreCase(provider);
    }

    /** Any dev guard configured? Without it the provider is used exactly as before. */
    public boolean hasDevGuard() {
        return devRedirectTo != null || !devAllowlist.isEmpty();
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

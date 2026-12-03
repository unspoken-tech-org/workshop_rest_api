package com.tproject.workshop.notification.whatsapp;

import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.SessionState;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.SessionSnapshot;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic health probe of the WAHA session that sends the automatic notifications.
 *
 * <p>Keeps {@code workshop_whatsapp_session_up} current and writes a structured event when the
 * state changes, so a disconnected number is visible before the first failed delivery. Without WAHA
 * there is no session to probe: it stays silent and never calls the provider. Failures are logged
 * at WARN because ERROR records outside a request fail the deploy canary.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "workshop.notifications.whatsapp",
        name = "session-probe-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class WhatsAppSessionProbe {

    static final long PROBE_INTERVAL_MILLIS = 60_000;

    private final WhatsAppNotificationProperties properties;
    private final WhatsAppSessionGateway gateway;
    private final WhatsAppObservability observability;

    private final AtomicReference<SessionState> lastState = new AtomicReference<>();

    @Scheduled(fixedDelay = PROBE_INTERVAL_MILLIS, initialDelay = PROBE_INTERVAL_MILLIS)
    public void probe() {
        if (!properties.usesWaha()) {
            return;
        }
        try {
            SessionSnapshot snapshot = gateway.snapshot();
            observability.sessionUp(snapshot.isConnected());

            SessionState state = SessionState.of(snapshot.status());
            SessionState previous = lastState.getAndSet(state);
            if (previous == null) {
                previous = SessionState.UNKNOWN;
            }
            if (previous != state) {
                observability.sessionStateChanged(previous, state);
            }
        } catch (RuntimeException e) {
            // The gateway contract says it never throws; a bug here must not become an ERROR log.
            observability.sessionUp(false);
            log.warn("WhatsApp session probe failed: {}", e.getClass().getSimpleName());
        }
    }
}

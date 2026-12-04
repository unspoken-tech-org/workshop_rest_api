package com.tproject.workshop.notification.whatsapp;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Adapter for the WAHA sessions API: {@code GET /api/sessions/{session}} for the state, {@code POST
 * /api/sessions/{session}/start} to start it (creating the session when it does not exist), {@code
 * GET /api/{session}/auth/qr} for the pairing QR Code and {@code POST
 * /api/sessions/{session}/logout} to disconnect the number.
 *
 * <p>The API key, when configured, goes in {@code X-Api-Key} (set on the {@link RestClient} by
 * {@link WhatsAppNotificationConfig}).
 */
public class WahaSessionClient implements WhatsAppSessionGateway {

    static final String SESSION_PATH = "/api/sessions/{session}";
    static final String START_PATH = "/api/sessions/{session}/start";
    static final String RESTART_PATH = "/api/sessions/{session}/restart";
    static final String STOP_PATH = "/api/sessions/{session}/stop";
    static final String LOGOUT_PATH = "/api/sessions/{session}/logout";
    static final String CREATE_SESSION_PATH = "/api/sessions";
    static final String QR_PATH = "/api/{session}/auth/qr";

    private static final String UNKNOWN_STATUS = "UNKNOWN";
    private static final String FAILED_STATUS = "FAILED";

    private final RestClient restClient;
    private final String session;

    public WahaSessionClient(RestClient restClient, String session) {
        this.restClient = restClient;
        this.session = session;
    }

    @Override
    public SessionSnapshot snapshot() {
        try {
            WahaSession response =
                    restClient.get().uri(SESSION_PATH, session).retrieve().body(WahaSession.class);
            if (response == null) {
                return SessionSnapshot.stopped();
            }
            return new SessionSnapshot(
                    Optional.ofNullable(response.status()).orElse(UNKNOWN_STATUS),
                    phoneOf(response));
        } catch (RestClientResponseException e) {
            return e.getStatusCode().value() == 404
                    ? SessionSnapshot.stopped()
                    : SessionSnapshot.unavailable();
        } catch (RestClientException e) {
            return SessionSnapshot.unavailable();
        }
    }

    @Override
    public SessionSnapshot start() {
        try {
            post(needsRestart() ? RESTART_PATH : START_PATH);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != 404) {
                return fallbackOn4xx(e);
            }
            if (!createSession()) {
                return SessionSnapshot.unavailable();
            }
        } catch (RestClientException e) {
            return SessionSnapshot.unavailable();
        }
        return snapshot();
    }

    @Override
    public Optional<QrCode> qrCode() {
        try {
            WahaQrCode response =
                    restClient
                            .get()
                            .uri(QR_PATH, session)
                            .accept(MediaType.APPLICATION_JSON)
                            .retrieve()
                            .body(WahaQrCode.class);
            if (response == null || response.data() == null || response.data().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(
                    new QrCode(
                            response.data(),
                            Optional.ofNullable(response.mimetype())
                                    .orElse(MediaType.IMAGE_PNG_VALUE)));
        } catch (RestClientException e) {
            return Optional.empty();
        }
    }

    @Override
    public SessionSnapshot logout() {
        try {
            post(LOGOUT_PATH);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != 404) {
                return fallbackOn4xx(e);
            }
        } catch (RestClientException e) {
            return SessionSnapshot.unavailable();
        }
        stopQuietly();
        return snapshot();
    }

    /**
     * WAHA ignores {@code start} for a session it already knows in FAILED/STOPPED ("Session is
     * already running."), so those states are recovered with {@code restart}. A missing session
     * (404) or an unreachable WAHA keep the plain {@code start} flow.
     */
    private boolean needsRestart() {
        try {
            WahaSession current =
                    restClient.get().uri(SESSION_PATH, session).retrieve().body(WahaSession.class);
            String status = current == null ? null : current.status();
            return FAILED_STATUS.equals(status) || SessionSnapshot.STOPPED.equals(status);
        } catch (RestClientException e) {
            return false;
        }
    }

    /**
     * A 4xx other than 401/403 (e.g. 409/422 for a session already started or already logged out)
     * means WAHA is reachable and the session is in some state: report it via snapshot().
     */
    private SessionSnapshot fallbackOn4xx(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        if (e.getStatusCode().is4xxClientError() && status != 401 && status != 403) {
            return snapshot();
        }
        return SessionSnapshot.unavailable();
    }

    private void post(String path) {
        restClient.post().uri(path, session).retrieve().toBodilessEntity();
    }

    private boolean createSession() {
        try {
            restClient
                    .post()
                    .uri(CREATE_SESSION_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("name", session, "start", true))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            return false;
        }
    }

    /** WAHA restarts the session after a logout; stopping leaves it disconnected. */
    private void stopQuietly() {
        try {
            post(STOP_PATH);
        } catch (RestClientException ignored) {
            // The logout already removed the pairing; a failed stop is reported by snapshot().
        }
    }

    private static String phoneOf(WahaSession response) {
        return Optional.ofNullable(response.me())
                .map(WahaSession.Me::id)
                .map(WahaSessionClient::digitsBeforeDomain)
                .filter(phone -> !phone.isBlank())
                .orElse(null);
    }

    private static String digitsBeforeDomain(String id) {
        int domain = id.indexOf('@');
        return domain < 0 ? id : id.substring(0, domain);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record WahaSession(String name, String status, Me me) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record Me(String id, String pushName) {}
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record WahaQrCode(String mimetype, String data) {}
}

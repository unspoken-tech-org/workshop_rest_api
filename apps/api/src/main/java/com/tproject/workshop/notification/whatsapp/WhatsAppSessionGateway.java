package com.tproject.workshop.notification.whatsapp;

import java.util.Optional;

/**
 * Port for managing the WhatsApp session that sends automatic notifications. Business code only
 * depends on this interface, so the provider (WAHA today) can be replaced through configuration.
 *
 * <p>Implementations must never throw: an unreachable provider is reported as {@link
 * SessionSnapshot#unavailable()}, which the API exposes as {@code UNAVAILABLE}.
 */
public interface WhatsAppSessionGateway {

    /** Current session state. */
    SessionSnapshot snapshot();

    /** Starts (or creates) the session when it is not running. */
    SessionSnapshot start();

    /** Current QR Code, empty when the session is not waiting for pairing. */
    Optional<QrCode> qrCode();

    /** Logs the number out and leaves the session stopped. */
    SessionSnapshot logout();

    /**
     * Session state.
     *
     * @param status provider status ({@code WORKING}, {@code SCAN_QR_CODE}, {@code STOPPED}, ...)
     * @param phone connected number in digits, when known
     */
    record SessionSnapshot(String status, String phone) {

        public static final String WORKING = "WORKING";
        public static final String SCAN_QR_CODE = "SCAN_QR_CODE";
        public static final String STOPPED = "STOPPED";
        public static final String UNAVAILABLE = "UNAVAILABLE";

        public static SessionSnapshot working(String phone) {
            return new SessionSnapshot(WORKING, phone);
        }

        public static SessionSnapshot stopped() {
            return new SessionSnapshot(STOPPED, null);
        }

        public static SessionSnapshot unavailable() {
            return new SessionSnapshot(UNAVAILABLE, null);
        }

        public boolean isConnected() {
            return WORKING.equals(status);
        }

        public boolean isUnavailable() {
            return UNAVAILABLE.equals(status);
        }
    }

    /** QR Code image ready to be decoded by the client. */
    record QrCode(String base64, String mimeType) {}
}

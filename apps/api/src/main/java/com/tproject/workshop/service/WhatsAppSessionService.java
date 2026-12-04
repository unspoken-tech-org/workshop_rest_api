package com.tproject.workshop.service;

import com.tproject.workshop.dto.whatsapp.WhatsAppQrCodeResponse;
import com.tproject.workshop.dto.whatsapp.WhatsAppStatusResponse;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProperties;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.SessionSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Manages the WhatsApp session behind automatic notifications (Configurações → Mensagens). When
 * automatic WhatsApp is disabled there is no session to manage: every operation reports {@code
 * DISABLED} instead of touching the provider.
 */
@Service
@RequiredArgsConstructor
public class WhatsAppSessionService {

    private final WhatsAppNotificationProperties properties;
    private final WhatsAppSessionGateway gateway;

    public WhatsAppStatusResponse status() {
        if (!properties.usesWaha()) {
            return disabled();
        }
        return response(gateway.snapshot());
    }

    /** Starts (or creates) the WAHA session and returns its state right after the request. */
    public WhatsAppStatusResponse start() {
        if (!properties.usesWaha()) {
            return disabled();
        }
        return response(gateway.start());
    }

    /**
     * Current pairing QR Code. The provider is only asked for the image while the session is
     * waiting for pairing, to keep the polling from the screen cheap.
     */
    public WhatsAppQrCodeResponse qrCode() {
        if (!properties.usesWaha()) {
            return new WhatsAppQrCodeResponse(WhatsAppStatusResponse.DISABLED, null, null);
        }
        SessionSnapshot snapshot = gateway.snapshot();
        if (!SessionSnapshot.SCAN_QR_CODE.equals(snapshot.status())) {
            return new WhatsAppQrCodeResponse(snapshot.status(), null, null);
        }
        return gateway.qrCode()
                .map(qr ->
                        new WhatsAppQrCodeResponse(snapshot.status(), qr.base64(), qr.mimeType()))
                .orElseGet(() -> new WhatsAppQrCodeResponse(snapshot.status(), null, null));
    }

    /** Disconnects the number (logout) and leaves the session stopped. */
    public WhatsAppStatusResponse logout() {
        if (!properties.usesWaha()) {
            return disabled();
        }
        return response(gateway.logout());
    }

    private WhatsAppStatusResponse response(SessionSnapshot snapshot) {
        String status =
                snapshot.status() == null ? WhatsAppStatusResponse.UNKNOWN : snapshot.status();
        return new WhatsAppStatusResponse(
                true,
                properties.provider(),
                SessionSnapshot.WORKING.equals(status),
                status,
                properties.waha().session(),
                snapshot.phone());
    }

    private WhatsAppStatusResponse disabled() {
        return new WhatsAppStatusResponse(
                false,
                properties.provider(),
                false,
                WhatsAppStatusResponse.DISABLED,
                properties.waha().session(),
                null);
    }
}

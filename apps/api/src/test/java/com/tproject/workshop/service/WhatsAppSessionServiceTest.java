package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tproject.workshop.dto.whatsapp.WhatsAppQrCodeResponse;
import com.tproject.workshop.dto.whatsapp.WhatsAppStatusResponse;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProperties;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.QrCode;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.SessionSnapshot;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WhatsAppSessionServiceTest {

    private static final String SESSION = "oficina";

    @Mock private WhatsAppSessionGateway gateway;

    @Test
    void shouldReportDisabled_whenAutomaticWhatsAppIsOff() {
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(false, "waha"), gateway);

        WhatsAppStatusResponse response = service.status();

        assertThat(response)
                .isEqualTo(
                        new WhatsAppStatusResponse(
                                false, "waha", false, "DISABLED", SESSION, null));
        verifyNoInteractions(gateway);
    }

    @Test
    void shouldReportDisabled_whenProviderIsNoop() {
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "noop"), gateway);

        assertThat(service.status().status()).isEqualTo(WhatsAppStatusResponse.DISABLED);
        assertThat(service.status().enabled()).isFalse();
        verifyNoInteractions(gateway);
    }

    @Test
    void shouldReturnDisabledQr_whenAutomaticWhatsAppIsOff() {
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(false, "waha"), gateway);

        assertThat(service.qrCode()).isEqualTo(new WhatsAppQrCodeResponse("DISABLED", null, null));
        verifyNoInteractions(gateway);
    }

    @Test
    void shouldReportConnectedWithPhone_whenSessionIsWorking() {
        when(gateway.snapshot()).thenReturn(SessionSnapshot.working("5511987654321"));
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppStatusResponse response = service.status();

        assertThat(response)
                .isEqualTo(
                        new WhatsAppStatusResponse(
                                true, "waha", true, "WORKING", SESSION, "5511987654321"));
    }

    @Test
    void shouldReportDisconnected_whenSessionWaitsForQrCode() {
        when(gateway.snapshot())
                .thenReturn(new SessionSnapshot(SessionSnapshot.SCAN_QR_CODE, null));
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppStatusResponse response = service.status();

        assertThat(response.connected()).isFalse();
        assertThat(response.status()).isEqualTo(SessionSnapshot.SCAN_QR_CODE);
    }

    @Test
    void shouldReportUnavailable_whenProviderIsUnreachable() {
        when(gateway.snapshot()).thenReturn(SessionSnapshot.unavailable());
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppStatusResponse response = service.status();

        assertThat(response.enabled()).isTrue();
        assertThat(response.connected()).isFalse();
        assertThat(response.status()).isEqualTo(WhatsAppStatusResponse.UNAVAILABLE);
    }

    @Test
    void shouldDelegateStartToGateway_whenAutomaticWhatsAppIsOn() {
        when(gateway.start()).thenReturn(SessionSnapshot.stopped());
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppStatusResponse response = service.start();

        assertThat(response.status()).isEqualTo(SessionSnapshot.STOPPED);
        verify(gateway).start();
    }

    @Test
    void shouldReturnQrCode_whenSessionWaitsForPairing() {
        when(gateway.snapshot())
                .thenReturn(new SessionSnapshot(SessionSnapshot.SCAN_QR_CODE, null));
        when(gateway.qrCode()).thenReturn(Optional.of(new QrCode("abc", "image/png")));
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppQrCodeResponse response = service.qrCode();

        assertThat(response)
                .isEqualTo(
                        new WhatsAppQrCodeResponse(
                                SessionSnapshot.SCAN_QR_CODE, "abc", "image/png"));
    }

    @Test
    void shouldNotAskForQr_whenSessionIsNotWaitingForPairing() {
        when(gateway.snapshot()).thenReturn(SessionSnapshot.working("5511987654321"));
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppQrCodeResponse response = service.qrCode();

        assertThat(response.qrCodeBase64()).isNull();
        assertThat(response.status()).isEqualTo(SessionSnapshot.WORKING);
        verify(gateway, never()).qrCode();
    }

    @Test
    void shouldReturnStatusWithoutImage_whenProviderHasNoQrCode() {
        when(gateway.snapshot())
                .thenReturn(new SessionSnapshot(SessionSnapshot.SCAN_QR_CODE, null));
        when(gateway.qrCode()).thenReturn(Optional.empty());
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppQrCodeResponse response = service.qrCode();

        assertThat(response).isEqualTo(new WhatsAppQrCodeResponse("SCAN_QR_CODE", null, null));
    }

    @Test
    void shouldDelegateLogoutToGateway_whenAutomaticWhatsAppIsOn() {
        when(gateway.logout()).thenReturn(SessionSnapshot.stopped());
        WhatsAppSessionService service =
                new WhatsAppSessionService(properties(true, "waha"), gateway);

        WhatsAppStatusResponse response = service.logout();

        assertThat(response.status()).isEqualTo(SessionSnapshot.STOPPED);
        verify(gateway).logout();
    }

    private static WhatsAppNotificationProperties properties(boolean enabled, String provider) {
        return new WhatsAppNotificationProperties(
                enabled,
                provider,
                new WhatsAppNotificationProperties.Waha(
                        "http://waha", SESSION, "secret", null, null),
                null,
                List.of());
    }
}

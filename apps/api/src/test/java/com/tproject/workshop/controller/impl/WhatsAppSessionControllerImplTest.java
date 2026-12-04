package com.tproject.workshop.controller.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.tproject.workshop.dto.whatsapp.WhatsAppQrCodeResponse;
import com.tproject.workshop.dto.whatsapp.WhatsAppStatusResponse;
import com.tproject.workshop.service.WhatsAppSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WhatsAppSessionControllerImplTest {

    private static final WhatsAppStatusResponse STATUS =
            new WhatsAppStatusResponse(true, "waha", true, "WORKING", "default", "5511987654321");

    @Mock private WhatsAppSessionService whatsAppSessionService;

    @InjectMocks private WhatsAppSessionControllerImpl controller;

    @Test
    void status_shouldReturnServiceStatus() {
        when(whatsAppSessionService.status()).thenReturn(STATUS);

        assertThat(controller.status()).isEqualTo(STATUS);
    }

    @Test
    void start_shouldReturnServiceStatus() {
        when(whatsAppSessionService.start()).thenReturn(STATUS);

        assertThat(controller.start()).isEqualTo(STATUS);
    }

    @Test
    void qrCode_shouldReturnServiceQrCode() {
        WhatsAppQrCodeResponse qrCode =
                new WhatsAppQrCodeResponse("SCAN_QR_CODE", "abc", "image/png");
        when(whatsAppSessionService.qrCode()).thenReturn(qrCode);

        assertThat(controller.qrCode()).isEqualTo(qrCode);
    }

    @Test
    void logout_shouldReturnServiceStatus() {
        when(whatsAppSessionService.logout()).thenReturn(STATUS);

        assertThat(controller.logout()).isEqualTo(STATUS);
    }
}

package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.WhatsAppSessionController;
import com.tproject.workshop.dto.whatsapp.WhatsAppQrCodeResponse;
import com.tproject.workshop.dto.whatsapp.WhatsAppStatusResponse;
import com.tproject.workshop.service.WhatsAppSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class WhatsAppSessionControllerImpl implements WhatsAppSessionController {

    private final WhatsAppSessionService whatsAppSessionService;

    @Override
    public WhatsAppStatusResponse status() {
        return whatsAppSessionService.status();
    }

    @Override
    public WhatsAppStatusResponse start() {
        return whatsAppSessionService.start();
    }

    @Override
    public WhatsAppQrCodeResponse qrCode() {
        return whatsAppSessionService.qrCode();
    }

    @Override
    public WhatsAppStatusResponse logout() {
        return whatsAppSessionService.logout();
    }
}

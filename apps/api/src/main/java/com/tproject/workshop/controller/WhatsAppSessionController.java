package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.whatsapp.WhatsAppQrCodeResponse;
import com.tproject.workshop.dto.whatsapp.WhatsAppStatusResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@Tag(
        name = "WhatsApp Session",
        description = "Status, pairing and disconnection of the WhatsApp number used by messages")
@RequestMapping("/v1/whatsapp-sessions")
public interface WhatsAppSessionController {

    @Operation(
            summary = "Get the WhatsApp session status",
            description =
                    "Reports whether automatic WhatsApp is enabled and whether the WAHA session "
                            + "is connected. Disabled environments return status DISABLED.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Status retrieved successfully")
    @GetMapping("/status")
    @ResponseStatus(HttpStatus.OK)
    WhatsAppStatusResponse status();

    @Operation(
            summary = "Start the WhatsApp session",
            description =
                    "Starts the WAHA session when it is stopped, creating it when it does not "
                            + "exist, and returns the state right after the request.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Session start requested")
    @PostMapping("/start")
    @ResponseStatus(HttpStatus.OK)
    WhatsAppStatusResponse start();

    @Operation(
            summary = "Get the pairing QR Code",
            description =
                    "Returns the current QR Code as base64 when the session is waiting for "
                            + "pairing; otherwise returns the session status without an image.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "QR Code retrieved successfully")
    @GetMapping("/qr")
    @ResponseStatus(HttpStatus.OK)
    WhatsAppQrCodeResponse qrCode();

    @Operation(
            summary = "Disconnect the WhatsApp number",
            description = "Logs the number out of the WAHA session and leaves it stopped.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Session disconnected")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.OK)
    WhatsAppStatusResponse logout();
}

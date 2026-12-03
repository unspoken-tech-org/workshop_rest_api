package com.tproject.workshop.dto.whatsapp;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "QR Code used to pair the WhatsApp number with the WAHA session")
public record WhatsAppQrCodeResponse(
        @Schema(
                        description = "Session status when the QR Code was requested",
                        example = "SCAN_QR_CODE")
                String status,
        @Schema(description = "QR Code PNG encoded as base64, null when there is nothing to scan")
                String qrCodeBase64,
        @Schema(description = "MIME type of the QR Code image", example = "image/png")
                String mimeType) {}

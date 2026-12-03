package com.tproject.workshop.dto.whatsapp;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Current state of the WhatsApp session used by automatic notifications")
public record WhatsAppStatusResponse(
        @Schema(
                        description = "Whether automatic WhatsApp notifications are enabled",
                        example = "true")
                boolean enabled,
        @Schema(description = "Configured provider identifier", example = "waha") String provider,
        @Schema(
                        description = "Whether the session is authenticated and ready to send",
                        example = "true")
                boolean connected,
        @Schema(
                        description = "Session status (DISABLED when automatic WhatsApp is off)",
                        example = "WORKING")
                String status,
        @Schema(description = "WAHA session name", example = "default") String session,
        @Schema(
                        description = "Connected WhatsApp number in digits, when available",
                        example = "5511987654321")
                String phone) {

    public static final String DISABLED = "DISABLED";
    public static final String UNAVAILABLE = "UNAVAILABLE";
    public static final String UNKNOWN = "UNKNOWN";
    public static final String WORKING = "WORKING";
    public static final String SCAN_QR_CODE = "SCAN_QR_CODE";
}

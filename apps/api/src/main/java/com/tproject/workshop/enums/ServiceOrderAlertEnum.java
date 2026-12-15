package com.tproject.workshop.enums;

import com.tproject.workshop.exception.BadRequestException;
import java.util.Locale;

/** Optional alerts of the service order list ({@code GET /v1/service-orders?alert=...}). */
public enum ServiceOrderAlertEnum {
    READY_AWAITING_PICKUP,
    WITHOUT_CONTACT,
    NEEDS_ATTENTION;

    /**
     * Canonical name of {@code value}, or {@code null} when the filter is absent. Case-insensitive
     * so the query parameter tolerates lower case from clients.
     */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(
                    "Alerta inválido: %s (use READY_AWAITING_PICKUP, WITHOUT_CONTACT ou NEEDS_ATTENTION)",
                    value);
        }
    }
}

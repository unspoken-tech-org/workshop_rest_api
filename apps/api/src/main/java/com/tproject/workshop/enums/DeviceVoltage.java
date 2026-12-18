package com.tproject.workshop.enums;

import com.tproject.workshop.exception.ValidationException;

/** Device supply voltage values accepted by the API and stored in customer_devices.voltage. */
public enum DeviceVoltage {
    V127,
    V220,
    BIVOLT,
    BATTERY_DC;

    /**
     * Parses an optional wire value. Only {@code null} means absent; any other value must be one of
     * the enum literals.
     */
    public static DeviceVoltage parseOptional(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return valueOf(raw);
        } catch (IllegalArgumentException e) {
            throw new ValidationException(
                    "Tensão inválida: '"
                            + raw
                            + "'. Valores aceitos: V127, V220, BIVOLT, BATTERY_DC");
        }
    }
}

package com.tproject.workshop.labelscan.extractor;

import java.util.Optional;

/**
 * A single extracted value with its confidence in {@code [0, 1]}. An absent or illegible field has
 * a {@code null} value and confidence {@code 0}.
 */
public record ExtractedField(String value, double confidence) {

    public ExtractedField {
        if (Double.isNaN(confidence) || confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
        value = Optional.ofNullable(value).map(String::trim).filter(v -> !v.isEmpty()).orElse(null);
        if (value == null) {
            confidence = 0.0;
        }
    }

    public static ExtractedField empty() {
        return new ExtractedField(null, 0.0);
    }

    public static ExtractedField of(String value, double confidence) {
        return new ExtractedField(value, confidence);
    }
}

package com.tproject.workshop.labelscan.extractor;

import java.util.Optional;

/**
 * Provider-agnostic extraction output. Fields not extracted ({@code lot}, {@code productCode},
 * {@code powerWatts}) are intentionally absent.
 */
public record LabelExtractionResult(
        ExtractedField brand,
        ExtractedField model,
        ExtractedField labelType,
        ExtractedField serialNumber,
        ExtractedField voltage,
        LabelQualityIssue qualityIssue,
        LabelExtractionTelemetry telemetry) {

    public LabelExtractionResult {
        brand = Optional.ofNullable(brand).orElse(ExtractedField.empty());
        model = Optional.ofNullable(model).orElse(ExtractedField.empty());
        labelType = Optional.ofNullable(labelType).orElse(ExtractedField.empty());
        serialNumber = Optional.ofNullable(serialNumber).orElse(ExtractedField.empty());
        voltage = Optional.ofNullable(voltage).orElse(ExtractedField.empty());
        telemetry =
                Optional.ofNullable(telemetry)
                        .orElseGet(
                                () -> new LabelExtractionTelemetry("unknown", 0, null, null, null));
    }
}

package com.tproject.workshop.labelscan.extractor;

import java.util.Optional;

/** Extraction telemetry stored with the label scan. */
public record LabelExtractionTelemetry(
        String llmModel, long latencyMs, Integer tokensIn, Integer tokensOut, Long costMicros) {

    public LabelExtractionTelemetry {
        llmModel =
                Optional.ofNullable(llmModel)
                        .map(String::trim)
                        .filter(v -> !v.isEmpty())
                        .orElse("unknown");
        if (latencyMs < 0) {
            latencyMs = 0;
        }
    }
}

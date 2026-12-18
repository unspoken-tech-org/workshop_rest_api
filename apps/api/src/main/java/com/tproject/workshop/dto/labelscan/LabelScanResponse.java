package com.tproject.workshop.dto.labelscan;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceColorResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/** {@code POST /v1/label-scans}: self-contained scan result (A1 contract §4.2). */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record LabelScanResponse(
        UUID scanId,
        @Schema(
                        nullable = true,
                        allowableValues = {"BLURRY", "GLARE", "TOO_DARK", "CUT_OFF"})
                String qualityIssue,
        boolean sampleOptInAvailable,
        Extracted extracted,
        Suggestion suggestion,
        ExistingDevice existingDevice,
        boolean serialOnOtherCustomer) {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Field(@Schema(nullable = true) String value, double confidence) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Extracted(
            Field brand, Field model, Field labelType, Field serialNumber, Field voltage) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record TypeSuggestion(
            @Schema(nullable = true) String value, @Schema(nullable = true) Integer typeId) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record BrandSuggestion(
            @Schema(nullable = true) String value, @Schema(nullable = true) Integer brandId) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ModelSuggestion(
            @Schema(nullable = true) String value, @Schema(nullable = true) Integer modelId) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Suggestion(
            TypeSuggestion type,
            BrandSuggestion brand,
            ModelSuggestion model,
            @Schema(nullable = true) String serialNumber,
            @Schema(
                            nullable = true,
                            allowableValues = {"V127", "V220", "BIVOLT", "BATTERY_DC"})
                    String voltage) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ExistingDevice(
            @Schema(allowableValues = {"SERIAL", "MODEL_WITHOUT_SERIAL", "NONE"}) String match,
            List<Candidate> candidates) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Candidate(
            int id,
            String code,
            int typeId,
            String typeName,
            int brandId,
            String brandName,
            int modelId,
            String modelName,
            List<CustomerDeviceColorResponse> colors,
            @Schema(nullable = true) String label,
            @Schema(nullable = true) String serialNumber,
            @Schema(nullable = true) String voltage,
            boolean disposed,
            boolean hasOpenOrder,
            @Schema(nullable = true) Integer openOrderId) {}
}

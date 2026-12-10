package com.tproject.workshop.dto.photo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** A deleted photo of a service order, from the order history. Dates are UTC ({@code ...Z}). */
public record PhotoDeletionResponse(
        @Schema(
                        description = "Category of the deleted photo",
                        allowableValues = {"ENTRADA", "DEFEITO", "PRONTO"},
                        example = "ENTRADA")
                String category,
        @Schema(description = "Who deleted it; null when unknown", nullable = true)
                ServiceOrderPhotoResponse.Technician technician,
        @Schema(description = "When it was deleted (UTC)", example = "2026-12-09T10:02:00Z")
                Instant deletedAt) {}

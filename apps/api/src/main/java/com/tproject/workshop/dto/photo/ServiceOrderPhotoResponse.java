package com.tproject.workshop.dto.photo;

import com.tproject.workshop.enums.PhotoCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** A confirmed photo of a service order. Dates are UTC instants ({@code ...Z}). */
public record ServiceOrderPhotoResponse(
        @Schema(example = "41") long id,
        @Schema(example = "DEFEITO") PhotoCategory category,
        Technician technician,
        @Schema(description = "When the upload started (UTC)", example = "2026-12-08T21:58:00Z")
                Instant createdAt,
        @Schema(example = "1600") int width,
        @Schema(example = "1200") int height,
        @Schema(description = "Size of the full-size file in bytes", example = "231044")
                int sizeBytes,
        @Schema(
                        description =
                                "Presigned GET of the full-size file, downloaded as"
                                        + " OS-{orderId}-{CATEGORY}-{n}.{ext}")
                String url,
        @Schema(description = "Presigned GET of the thumbnail") String thumbnailUrl,
        @Schema(
                        description = "Expiry of url and thumbnailUrl (UTC)",
                        example = "2026-12-08T22:13:00Z")
                Instant urlExpiresAt) {

    public record Technician(
            @Schema(example = "3") int id, @Schema(example = "Carlos") String name) {}
}

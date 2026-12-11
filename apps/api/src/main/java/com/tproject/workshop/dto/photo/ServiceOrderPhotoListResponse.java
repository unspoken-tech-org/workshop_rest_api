package com.tproject.workshop.dto.photo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Confirmed photos of a service order plus the trail of deleted ones. */
public record ServiceOrderPhotoListResponse(
        @Schema(description = "Number of confirmed photos", example = "5") int count,
        @Schema(description = "Maximum photos per order", example = "8") int max,
        @Schema(description = "Confirmed photos: ENTRADA, DEFEITO, PRONTO, then createdAt, id")
                List<ServiceOrderPhotoResponse> items,
        @Schema(description = "Deleted photos, most recent first; empty when none")
                List<PhotoDeletionResponse> deletions) {}

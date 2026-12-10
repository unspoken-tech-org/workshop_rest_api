package com.tproject.workshop.dto.photo;

import com.tproject.workshop.enums.PhotoCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Upload intent of one photo (full size plus thumbnail, both already compressed by the client).
 * {@code category} and {@code contentType} are plain strings so an unknown value answers a
 * validation error, like the other fields.
 */
public record PhotoUploadIntentRequest(
        @Schema(
                        description = "Photo category",
                        example = "DEFEITO",
                        allowableValues = {"ENTRADA", "DEFEITO", "PRONTO"})
                @NotNull(message = "A categoria da foto é obrigatória")
                @Pattern(
                        regexp = "ENTRADA|DEFEITO|PRONTO",
                        message = "A categoria da foto deve ser ENTRADA, DEFEITO ou PRONTO")
                String category,
        @Schema(description = "Technician who took the photo", example = "3")
                @NotNull(message = "O técnico é obrigatório")
                Integer technicianId,
        @Schema(
                        description = "Content type of both files",
                        example = "image/webp",
                        allowableValues = {"image/webp", "image/jpeg"})
                @NotNull(message = "O tipo da foto é obrigatório")
                @Pattern(
                        regexp = "image/webp|image/jpeg",
                        message = "A foto deve ser image/webp ou image/jpeg")
                String contentType,
        @Schema(description = "Exact size of the full-size file in bytes", example = "231044")
                @NotNull(message = "O tamanho da foto é obrigatório")
                @Positive(message = "O tamanho da foto deve ser positivo")
                @Max(value = MAX_SIZE_BYTES, message = "A foto deve ter no máximo 2 MB")
                Long sizeBytes,
        @Schema(description = "Exact size of the thumbnail in bytes", example = "18210")
                @NotNull(message = "O tamanho da miniatura é obrigatório")
                @Positive(message = "O tamanho da miniatura deve ser positivo")
                @Max(
                        value = MAX_THUMBNAIL_SIZE_BYTES,
                        message = "A miniatura deve ter no máximo 200 KB")
                Long thumbnailSizeBytes,
        @Schema(description = "Width in pixels of the full-size file", example = "1600")
                @NotNull(message = "A largura da foto é obrigatória")
                @Positive(message = "A largura da foto deve ser positiva")
                @Max(value = MAX_DIMENSION, message = "A largura da foto deve ser no máximo 1600")
                Integer width,
        @Schema(description = "Height in pixels of the full-size file", example = "1200")
                @NotNull(message = "A altura da foto é obrigatória")
                @Positive(message = "A altura da foto deve ser positiva")
                @Max(value = MAX_DIMENSION, message = "A altura da foto deve ser no máximo 1600")
                Integer height) {

    public static final long MAX_SIZE_BYTES = 2_097_152;
    public static final long MAX_THUMBNAIL_SIZE_BYTES = 204_800;
    public static final long MAX_DIMENSION = 1600;

    public PhotoCategory photoCategory() {
        return PhotoCategory.valueOf(category);
    }
}

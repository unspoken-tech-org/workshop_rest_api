package com.tproject.workshop.dto.photo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;

/** Where and how the client uploads the two files of a pending photo. */
public record PhotoUploadIntentResponse(
        @Schema(description = "Pending photo, confirmed after both uploads", example = "41")
                long photoId,
        @Schema(description = "Presigned PUT of the full-size file") String uploadUrl,
        @Schema(description = "Presigned PUT of the thumbnail") String thumbnailUploadUrl,
        @Schema(
                        description =
                                "Headers to send with both PUTs, exactly as given (Content-Length"
                                        + " must equal the declared size and is set by the HTTP"
                                        + " client)",
                        example = "{\"Content-Type\": \"image/webp\"}")
                Map<String, String> requiredHeaders,
        @Schema(description = "Expiry of both upload URLs (UTC)", example = "2026-12-08T22:10:00Z")
                Instant expiresAt) {}

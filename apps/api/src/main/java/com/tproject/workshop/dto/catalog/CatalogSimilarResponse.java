package com.tproject.workshop.dto.catalog;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record CatalogSimilarResponse(
        @Schema(description = "Record that creating this name would return", nullable = true)
                // The API omits nulls by default; here null is the answer "does not exist".
                @JsonInclude(JsonInclude.Include.ALWAYS)
                CatalogMatchResponse existing,
        @Schema(description = "Up to 3 look-alikes, most similar first; empty if existing is set")
                List<CatalogMatchResponse> similar) {}

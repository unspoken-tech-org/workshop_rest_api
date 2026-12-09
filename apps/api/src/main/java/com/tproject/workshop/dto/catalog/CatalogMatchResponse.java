package com.tproject.workshop.dto.catalog;

import io.swagger.v3.oas.annotations.media.Schema;

public record CatalogMatchResponse(
        @Schema(example = "12") int id,
        @Schema(example = "electrolux") String name,
        @Schema(
                        description =
                                "Physical devices linked to the record; for MODEL, only those of the given brand",
                        example = "873")
                long deviceCount) {}

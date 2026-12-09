package com.tproject.workshop.dto.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Model found by the search")
public record ModelSearchResponse(
        @Schema(example = "340") Integer idModel,
        @Schema(example = "stk13") String model,
        @Schema(description = "Whether the brand has this model in the searched type")
                boolean inSelectedType,
        @Schema(
                        description =
                                "Types the brand has this model in, most used first; empty when inSelectedType is true",
                        example = "[\"aspirador vertical\", \"aspirador\"]")
                List<String> typeNames) {}

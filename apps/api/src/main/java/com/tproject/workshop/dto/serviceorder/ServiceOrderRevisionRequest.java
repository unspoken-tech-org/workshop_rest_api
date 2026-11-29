package com.tproject.workshop.dto.serviceorder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record ServiceOrderRevisionRequest(
        @Schema(description = "Target revision flag", example = "true")
                @NotNull(message = "A revisão é obrigatória")
                Boolean revision,
        @Schema(description = "Delivered order of the same device this revision comes from")
                Integer originOrderId) {}

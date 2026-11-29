package com.tproject.workshop.dto.serviceorder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record ServiceOrderUrgencyRequest(
        @Schema(description = "Target urgency", example = "true")
                @NotNull(message = "A urgência é obrigatória")
                Boolean urgency) {}

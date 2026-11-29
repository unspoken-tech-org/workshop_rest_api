package com.tproject.workshop.dto.serviceorder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record ServiceOrderDepartureDateRequest(
        @Schema(description = "Corrected departure date", example = "2026-11-20T10:00:00")
                @NotNull(message = "A data de saída é obrigatória")
                LocalDateTime departureDate) {}

package com.tproject.workshop.dto.serviceorder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Partial update of an open order: {@code null} keeps the persisted value. */
public record ServiceOrderUpdateRequest(
        @Schema(description = "Reported problem", example = "Não liga")
                @Size(min = 1, message = "O problema do aparelho não pode ser vazio")
                String problem,
        @Schema(description = "Notes") String observation,
        @Schema(description = "Budget description") String budget,
        @Schema(description = "Budget fee", example = "50.00")
                @DecimalMin(value = "0.00", message = "O valor do orçamento não pode ser negativo")
                @Digits(integer = 13, fraction = 2, message = "Valor inválido")
                BigDecimal budgetFee,
        @Schema(description = "Service value", example = "250.00")
                @DecimalMin(value = "0.00", message = "O valor do serviço não pode ser negativo")
                @Digits(integer = 13, fraction = 2, message = "Valor inválido")
                BigDecimal serviceValue,
        @Schema(description = "Technician", example = "8") Integer technicianId,
        @Schema(description = "Entry date") LocalDateTime entryDate,
        @Schema(description = "Rejected on open orders; use the departure-date route when closed")
                LocalDateTime departureDate,
        @Schema(description = "Warranty in days (0 = none)", example = "90")
                @Min(value = 0, message = "A garantia não pode ser negativa")
                Integer warrantyDays,
        @Schema(description = "Replaces the accessories when present")
                @Size(max = 30, message = "No máximo 30 acessórios")
                List<@NotBlank(message = "O acessório não pode ser vazio") String> accessories) {}

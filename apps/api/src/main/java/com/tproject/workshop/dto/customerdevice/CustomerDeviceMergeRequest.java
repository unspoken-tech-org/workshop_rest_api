package com.tproject.workshop.dto.customerdevice;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;

public record CustomerDeviceMergeRequest(
        @Schema(
                        description = "Physical device IDs to merge into the target device",
                        example = "[102, 105]")
                @NotEmpty(message = "Informe ao menos um aparelho de origem para unificar")
                List<
                                @NotNull(message = "O id do aparelho de origem não pode ser nulo")
                                @Positive(message = "O id do aparelho de origem deve ser positivo")
                                Integer>
                        sourceIds) {}

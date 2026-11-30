package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.enums.DeviceStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record ServiceOrderStatusRequest(
        @Schema(description = "Target status", example = "EM_ANDAMENTO")
                @NotNull(message = "O status é obrigatório")
                DeviceStatusEnum status) {}

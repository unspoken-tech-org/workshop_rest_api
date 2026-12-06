package com.tproject.workshop.dto.customerdevice;

import com.tproject.workshop.dto.serviceorder.TypeBrandModelInputDtoRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CustomerDeviceCreateRequest(
        @Schema(description = "Owner customer identifier", example = "15")
                @NotNull(message = "O id do cliente é obrigatório")
                @Positive(message = "O id do cliente deve ser positivo")
                Integer customerId,
        @Schema(description = "Type, brand, and model mapping")
                @NotNull(message = "A relação entre tipo, marca e modelo do aparelho é obrigatória")
                @Valid
                TypeBrandModelInputDtoRecord typeBrandModel,
        @Schema(description = "Device colors", example = "[\"preto\",\"azul\"]")
                @NotEmpty(message = "A lista de cores é obrigatória")
                List<@NotBlank(message = "A cor não pode ser vazia") String> colors,
        @Schema(description = "Optional factory serial number", example = "SN-987654")
                @Size(max = 120, message = "O número de série deve ter no máximo 120 caracteres")
                String serialNumber,
        @Schema(
                        description = "Optional visual label for counter disambiguation",
                        example = "Furadeira do galpão")
                @Size(max = 120, message = "O apelido deve ter no máximo 120 caracteres")
                String label,
        @Schema(
                        description = "Optional physical notes",
                        example = "Cabo com fita isolante vermelha")
                String physicalNotes) {}

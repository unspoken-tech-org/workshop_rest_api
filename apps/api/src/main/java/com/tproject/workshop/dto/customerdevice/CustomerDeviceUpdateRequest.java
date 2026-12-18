package com.tproject.workshop.dto.customerdevice;

import com.tproject.workshop.dto.serviceorder.TypeBrandModelInputDtoRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CustomerDeviceUpdateRequest(
        @Schema(description = "Updated type, brand, and model mapping") @Valid
                TypeBrandModelInputDtoRecord typeBrandModel,
        @Schema(description = "Updated device colors", example = "[\"preto\",\"branco\"]")
                List<@NotBlank(message = "A cor não pode ser vazia") String> colors,
        @Schema(description = "Updated serial number", example = "SN-123456")
                @Size(max = 120, message = "O número de série deve ter no máximo 120 caracteres")
                String serialNumber,
        @Schema(description = "Updated visual label", example = "Secador principal")
                @Size(max = 120, message = "O apelido deve ter no máximo 120 caracteres")
                String label,
        @Schema(description = "Updated physical notes", example = "Risco na tampa superior")
                String physicalNotes,
        @Schema(
                        description =
                                "Device voltage: omitted/null keeps, enum value sets, empty string clears",
                        example = "V220",
                        allowableValues = {"V127", "V220", "BIVOLT", "BATTERY_DC", ""})
                String voltage,
        @Schema(
                        description =
                                "Optional label scan (UUID from POST /v1/label-scans) consumed"
                                        + " atomically with this save",
                        example = "6f1c2b9e-0d7a-4c1e-9d5e-3b8f2a1c4d5e",
                        format = "uuid")
                String labelScanId) {}

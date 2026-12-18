package com.tproject.workshop.dto.serviceorder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * Opens a service order for an existing physical device ({@code customerDeviceId}) or registers a
 * new one in the same transaction ({@code newDevice}); exactly one of them is required.
 */
public record ServiceOrderCreateRequest(
        @Schema(description = "Existing physical device (re-entry)", example = "1423")
                Integer customerDeviceId,
        @Schema(description = "New physical device registered with the order") @Valid
                NewDevice newDevice,
        @Schema(description = "Technician assigned at intake", example = "8") Integer technicianId,
        @Schema(description = "Reported problem", example = "Não liga")
                @NotBlank(message = "O problema do aparelho é obrigatório")
                String problem,
        @Schema(description = "Notes", example = "Cliente pediu peça original") String observation,
        @Schema(description = "Budget fee charged at intake", example = "50.00")
                @DecimalMin(value = "0.00", message = "O valor do orçamento não pode ser negativo")
                @Digits(integer = 13, fraction = 2, message = "Valor inválido")
                BigDecimal budgetFee,
        @Schema(description = "Priority handling", example = "false") boolean urgency,
        @Schema(description = "Opens as a warranty revision", example = "false") boolean revision,
        @Schema(description = "Order this revision comes from", example = "1400")
                Integer originOrderId,
        @Schema(description = "Contracted warranty in days (0 = none)", example = "90")
                @Min(value = 0, message = "A garantia não pode ser negativa")
                Integer warrantyDays,
        @Schema(description = "Accessories left with the device", example = "[\"Carregador\"]")
                @Size(max = 30, message = "No máximo 30 acessórios")
                List<@NotBlank(message = "O acessório não pode ser vazio") String> accessories,
        @Schema(
                        description =
                                "Sends the SERVICE_ORDER_CREATED WhatsApp notification after the order"
                                        + " is created (asynchronous; never fails the request)",
                        example = "false",
                        defaultValue = "false")
                Boolean notifyCustomer,
        @Schema(
                        description =
                                "Customer phone that receives the notification; defaults to the main phone",
                        example = "12")
                Integer notifyPhoneId,
        @Schema(
                        description =
                                "Optional label scan (UUID from POST /v1/label-scans) consumed"
                                        + " atomically with this save",
                        example = "6f1c2b9e-0d7a-4c1e-9d5e-3b8f2a1c4d5e",
                        format = "uuid")
                String labelScanId) {

    /** Absent means false, so clients that do not know the field never send notifications. */
    public boolean shouldNotifyCustomer() {
        return Boolean.TRUE.equals(notifyCustomer);
    }

    public record NewDevice(
            @Schema(description = "Owner customer", example = "15")
                    @NotNull(message = "O id do cliente é obrigatório")
                    Integer customerId,
            @Schema(description = "Type, brand and model")
                    @NotNull(
                            message =
                                    "A relação entre tipo, marca e modelo do aparelho é obrigatória")
                    @Valid
                    TypeBrandModelInputDtoRecord typeBrandModel,
            @Schema(description = "Colors", example = "[\"preto\"]")
                    @NotEmpty(message = "A lista de cores é obrigatória")
                    List<@NotBlank(message = "A cor não pode ser vazia") String> colors,
            @Schema(description = "Serial number", example = "SN123")
                    @Size(
                            max = 120,
                            message = "O número de série deve ter no máximo 120 caracteres")
                    String serialNumber,
            @Schema(description = "Workshop label", example = "Etiqueta 42")
                    @Size(max = 120, message = "A etiqueta deve ter no máximo 120 caracteres")
                    String label,
            @Schema(description = "Physical notes", example = "Risco na tampa")
                    String physicalNotes,
            @Schema(
                            description = "Device voltage",
                            example = "V127",
                            allowableValues = {"V127", "V220", "BIVOLT", "BATTERY_DC"})
                    String voltage) {}
}

package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ServiceOrderStatusRequest(
        @Schema(description = "Target status", example = "EM_ANDAMENTO")
                @NotNull(message = "O status é obrigatório")
                ServiceOrderStatusEnum status,
        @Schema(
                        description =
                                "When the target status is PRONTO, sends the SERVICE_ORDER_READY WhatsApp"
                                        + " notification (asynchronous; never fails the request)",
                        example = "false",
                        defaultValue = "false")
                Boolean notifyCustomer,
        @Schema(
                        description =
                                "Customer phone that receives the notification; defaults to the main phone",
                        example = "12")
                Integer notifyPhoneId,
        @Schema(
                        description = "Replaces the template text for this notification only",
                        example = "Seu aparelho está pronto! Retire até sexta.")
                @Size(max = 4096, message = "A mensagem deve ter no máximo 4096 caracteres")
                String customMessage) {

    public ServiceOrderStatusRequest(ServiceOrderStatusEnum status) {
        this(status, null, null, null);
    }

    /** Absent means false, so clients that do not know the field never send notifications. */
    public boolean shouldNotifyCustomer() {
        return Boolean.TRUE.equals(notifyCustomer);
    }
}

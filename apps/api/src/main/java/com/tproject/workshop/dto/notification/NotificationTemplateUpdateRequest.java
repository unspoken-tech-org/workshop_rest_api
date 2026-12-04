package com.tproject.workshop.dto.notification;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * Partial update of a notification template: send {@code body}, {@code enabled}, or {@code
 * restoreDefault} (never {@code body} together with {@code restoreDefault}). Absent fields are left
 * untouched.
 */
@Schema(description = "Partial update of a notification template")
public record NotificationTemplateUpdateRequest(
        @Schema(
                        description =
                                "New message body with {cliente}, {os}, {aparelho}, {valor}, {saldo}, {acessorios}, {defeito}, {laudo} and {garantia} placeholders",
                        example = "Olá {cliente}, seu {aparelho} (OS #{os}) está pronto!")
                @Size(
                        max = 1000,
                        message = "O texto do template deve ter no máximo 1000 caracteres")
                String body,
        @Schema(
                        description = "Turns automatic notifications for this template on or off",
                        example = "false")
                Boolean enabled,
        @Schema(
                        description = "Restores the original body; cannot be combined with body",
                        example = "true")
                Boolean restoreDefault) {}

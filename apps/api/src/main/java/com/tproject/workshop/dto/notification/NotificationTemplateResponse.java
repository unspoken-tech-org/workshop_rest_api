package com.tproject.workshop.dto.notification;

import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.model.NotificationTemplate;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "Editable notification template")
public record NotificationTemplateResponse(
        @Schema(description = "Stable template key", example = "SERVICE_ORDER_CREATED") String key,
        @Schema(
                        description = "Current message body with {placeholders}",
                        example = "Olá {cliente}, recebemos seu {aparelho} (OS #{os}).")
                String body,
        @Schema(
                        description = "Original body, used to restore the template",
                        example = "Olá {cliente}, recebemos seu {aparelho} (OS #{os}).")
                String defaultBody,
        @Schema(description = "Whether automatic notifications use this template", example = "true")
                boolean enabled,
        @Schema(example = "2026-12-03T10:15:30") LocalDateTime updatedAt) {

    public static NotificationTemplateResponse from(NotificationTemplate template) {
        return new NotificationTemplateResponse(
                template.getKey(),
                template.getBody(),
                NotificationTemplateKey.defaultBodyFor(template.getKey()),
                template.isEnabled(),
                template.getUpdatedAt());
    }
}

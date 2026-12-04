package com.tproject.workshop.enums;

import java.util.Arrays;
import java.util.Optional;

/**
 * Chaves conhecidas de templates de notificação e seus textos padrão. O banco guarda o texto
 * editável ({@code notification_templates}); o padrão vive aqui para permitir restaurar o conteúdo
 * original depois de uma edição.
 */
public enum NotificationTemplateKey {
    SERVICE_ORDER_CREATED(
            "Olá {cliente}, recebemos seu {aparelho} (OS #{os})."
                    + " Assim que houver novidade, avisaremos por aqui!"),
    SERVICE_ORDER_READY(
            "Olá {cliente}, seu {aparelho} (OS #{os}) está pronto para retirada! Valor: {valor}.");

    private final String defaultBody;

    NotificationTemplateKey(String defaultBody) {
        this.defaultBody = defaultBody;
    }

    public String defaultBody() {
        return defaultBody;
    }

    /** Texto padrão da chave informada, ou {@code null} quando a chave não é conhecida. */
    public static String defaultBodyFor(String key) {
        return fromString(key).map(NotificationTemplateKey::defaultBody).orElse(null);
    }

    public static Optional<NotificationTemplateKey> fromString(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String normalized = value.trim();
        return Arrays.stream(values())
                .filter(key -> key.name().equalsIgnoreCase(normalized))
                .findFirst();
    }
}

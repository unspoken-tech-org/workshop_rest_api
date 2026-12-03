package com.tproject.workshop.notification.whatsapp;

import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Adapter for WAHA Core (NOWEB engine): {@code POST /api/sendText} with the session, the chat id
 * ({@code 55<digits>@c.us}) and the text. The API key, when configured, goes in {@code X-Api-Key}
 * (set on the {@link RestClient} by {@link WhatsAppNotificationConfig}).
 */
public class WahaWhatsAppNotificationProvider implements WhatsAppNotificationProvider {

    static final String SEND_TEXT_PATH = "/api/sendText";

    private final RestClient restClient;
    private final String session;

    public WahaWhatsAppNotificationProvider(RestClient restClient, String session) {
        this.restClient = restClient;
        this.session = session;
    }

    @Override
    public void send(String phoneNumber, String text) {
        String chatId = WhatsAppPhoneNormalizer.toChatId(phoneNumber);
        try {
            restClient
                    .post()
                    .uri(SEND_TEXT_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("session", session, "chatId", chatId, "text", text))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new WhatsAppDeliveryException("WAHA recusou o envio: " + e.getMessage(), e);
        }
    }

    @Override
    public String name() {
        return WhatsAppNotificationProperties.WAHA;
    }
}

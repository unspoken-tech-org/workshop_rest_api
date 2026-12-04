package com.tproject.workshop.notification.whatsapp;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Adapter for WAHA Core (NOWEB engine): {@code POST /api/sendText} with the session, the chat id
 * and the text.
 *
 * <p>The chat id is resolved first with {@code GET /api/contacts/check-exists}: older Brazilian
 * mobile numbers are registered on WhatsApp without the 9th digit, and a message sent to the {@code
 * 55<digits>@c.us} guess is accepted by WAHA (201) but never delivered. A number WhatsApp does not
 * know, or a failed lookup, fails the delivery; the message is never sent to an unverified chat id.
 * The API key, when configured, goes in {@code X-Api-Key} (set on the {@link RestClient} by {@link
 * WhatsAppNotificationConfig}).
 */
@Slf4j
public class WahaWhatsAppNotificationProvider implements WhatsAppNotificationProvider {

    static final String SEND_TEXT_PATH = "/api/sendText";
    static final String CHECK_EXISTS_PATH = "/api/contacts/check-exists";

    /** Subset of the WAHA check-exists answer the adapter needs. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record CheckExistsResponse(Boolean numberExists, String chatId) {}

    private final RestClient restClient;
    private final String session;

    public WahaWhatsAppNotificationProvider(RestClient restClient, String session) {
        this.restClient = restClient;
        this.session = session;
    }

    @Override
    public void send(String phoneNumber, String text) {
        String chatId = resolveChatId(WhatsAppPhoneNormalizer.toCanonicalDigits(phoneNumber));
        try {
            restClient
                    .post()
                    .uri(SEND_TEXT_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("session", session, "chatId", chatId, "text", text))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new WhatsAppDeliveryException("WAHA recusou o envio" + statusOf(e), e);
        }
    }

    @Override
    public String name() {
        return WhatsAppNotificationProperties.WAHA;
    }

    private String resolveChatId(String digits) {
        CheckExistsResponse response;
        try {
            response =
                    restClient
                            .get()
                            .uri(uri ->
                                    uri.path(CHECK_EXISTS_PATH)
                                            .queryParam("phone", digits)
                                            .queryParam("session", session)
                                            .build())
                            .retrieve()
                            .body(CheckExistsResponse.class);
        } catch (RestClientException e) {
            throw new WhatsAppDeliveryException(
                    "WAHA não verificou o número no WhatsApp" + statusOf(e), e);
        }
        if (response == null || !Boolean.TRUE.equals(response.numberExists())) {
            log.warn(
                    "WhatsApp delivery skipped: the destination is not registered on WhatsApp (destination omitted)");
            throw new WhatsAppDeliveryException("Número não registrado no WhatsApp");
        }
        if (response.chatId() == null || response.chatId().isBlank()) {
            throw new WhatsAppDeliveryException("WAHA não retornou o chatId do número");
        }
        return response.chatId();
    }

    /** Only the HTTP status: the WAHA body may echo the phone number or message (PII). */
    private static String statusOf(RestClientException e) {
        return e instanceof RestClientResponseException response
                ? " (HTTP " + response.getStatusCode().value() + ")"
                : "";
    }
}

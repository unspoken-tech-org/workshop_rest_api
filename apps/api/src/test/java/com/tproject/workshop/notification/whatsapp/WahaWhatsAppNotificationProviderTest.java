package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class WahaWhatsAppNotificationProviderTest {

    private static final String BASE_URL = "http://waha.local";

    private MockRestServiceServer server;
    private WahaWhatsAppNotificationProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder =
                RestClient.builder().baseUrl(BASE_URL).defaultHeader("X-Api-Key", "secret");
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new WahaWhatsAppNotificationProvider(builder.build(), "oficina");
    }

    @Test
    void shouldPostSendTextWithSessionAndChatId_whenProviderAccepts() {
        server.expect(requestTo(BASE_URL + "/api/sendText"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Api-Key", "secret"))
                .andExpect(
                        content()
                                .json(
                                        """
                                        {"session":"oficina","chatId":"5511987654321@c.us",\
                                        "text":"Olá"}
                                        """,
                                        JsonCompareMode.STRICT))
                .andRespond(withStatus(HttpStatus.CREATED));

        assertThatCode(() -> provider.send("(11) 98765-4321", "Olá")).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void shouldThrowDeliveryException_whenProviderAnswersError() {
        server.expect(requestTo(BASE_URL + "/api/sendText")).andRespond(withServerError());

        assertThatThrownBy(() -> provider.send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
    }

    @Test
    void shouldThrowDeliveryException_whenPhoneIsInvalid() {
        assertThatThrownBy(() -> provider.send("123", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
        server.verify();
    }
}

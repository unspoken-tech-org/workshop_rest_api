package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

    private void expectCheckExists(String phone, String responseJson) {
        server.expect(
                        requestTo(
                                BASE_URL
                                        + "/api/contacts/check-exists?phone="
                                        + phone
                                        + "&session=oficina"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Api-Key", "secret"))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));
    }

    @Test
    void shouldPostSendTextWithSessionAndChatId_whenProviderAccepts() {
        expectCheckExists(
                "5511987654321",
                """
                {"numberExists":true,"chatId":"5511987654321@c.us"}
                """);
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
    void shouldSendToResolvedChatId_whenNumberIsRegisteredWithoutNinthDigit() {
        expectCheckExists(
                "5544999019787",
                """
                {"numberExists":true,"chatId":"554499019787@c.us"}
                """);
        server.expect(requestTo(BASE_URL + "/api/sendText"))
                .andExpect(
                        content()
                                .json(
                                        """
                                        {"session":"oficina","chatId":"554499019787@c.us",\
                                        "text":"Olá"}
                                        """,
                                        JsonCompareMode.STRICT))
                .andRespond(withStatus(HttpStatus.CREATED));

        assertThatCode(() -> provider.send("44999019787", "Olá")).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void shouldNotSendAndThrow_whenNumberIsNotOnWhatsApp() {
        expectCheckExists(
                "5511987654321",
                """
                {"numberExists":false,"chatId":null}
                """);

        assertThatThrownBy(() -> provider.send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class)
                .hasMessageNotContaining("987654321");
        server.verify();
    }

    @Test
    void shouldNotSendAndThrow_whenCheckExistsFails() {
        server.expect(
                        requestTo(
                                BASE_URL
                                        + "/api/contacts/check-exists?phone=5511987654321"
                                        + "&session=oficina"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> provider.send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class)
                .hasMessageContaining("HTTP 500");
        server.verify();
    }

    @Test
    void shouldThrowDeliveryException_whenProviderAnswersError() {
        expectCheckExists(
                "5511987654321",
                """
                {"numberExists":true,"chatId":"5511987654321@c.us"}
                """);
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

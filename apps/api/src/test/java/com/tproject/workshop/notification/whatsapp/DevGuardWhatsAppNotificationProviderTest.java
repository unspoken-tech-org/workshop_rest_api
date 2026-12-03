package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

@ExtendWith(MockitoExtension.class)
class DevGuardWhatsAppNotificationProviderTest {

    private static final String BASE_URL = "http://waha.local";

    @Mock private WhatsAppNotificationProvider delegate;

    @Test
    void shouldSendToOriginalDestination_whenGuardIsDisabled() {
        var provider = new DevGuardWhatsAppNotificationProvider(delegate, null, List.of());

        provider.send("(11) 98765-4321", "Olá");

        verify(delegate).send("(11) 98765-4321", "Olá");
    }

    @Test
    void shouldRedirectToConfiguredNumber_whenDevRedirectIsSet() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var waha = new WahaWhatsAppNotificationProvider(builder.build(), "oficina");
        var provider = new DevGuardWhatsAppNotificationProvider(waha, "21999998888", List.of());

        server.expect(requestTo(BASE_URL + "/api/sendText"))
                .andExpect(
                        content()
                                .json(
                                        """
                                        {"session":"oficina","chatId":"5521999998888@c.us",\
                                        "text":"Olá"}
                                        """,
                                        JsonCompareMode.STRICT))
                .andRespond(withStatus(HttpStatus.CREATED));

        assertThatCode(() -> provider.send("(11) 98765-4321", "Olá")).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void shouldAllowDestination_whenItIsInTheAllowlist() {
        var provider =
                new DevGuardWhatsAppNotificationProvider(
                        delegate, null, List.of("(11) 98765-4321", "21999998888"));

        provider.send("11987654321", "Olá");

        verify(delegate).send("11987654321", "Olá");
    }

    @Test
    void shouldBlockDestination_whenItIsNotInTheAllowlist() {
        var provider =
                new DevGuardWhatsAppNotificationProvider(delegate, null, List.of("11987654321"));

        assertThatThrownBy(() -> provider.send("21999998888", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
        verifyNoInteractions(delegate);
    }

    @Test
    void shouldPreferRedirect_whenRedirectAndAllowlistAreBothSet() {
        var provider =
                new DevGuardWhatsAppNotificationProvider(
                        delegate, "21999998888", List.of("1133334444"));

        provider.send("11987654321", "Olá");

        verify(delegate).send("5521999998888", "Olá");
        verify(delegate, never()).send("11987654321", "Olá");
    }

    @Test
    void shouldFailFast_whenAllowlistHasAnInvalidNumber() {
        assertThatThrownBy(() ->
                        new DevGuardWhatsAppNotificationProvider(delegate, null, List.of("123")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldKeepDelegateProviderName() {
        when(delegate.name()).thenReturn(WhatsAppNotificationProperties.WAHA);
        var provider = new DevGuardWhatsAppNotificationProvider(delegate, null, List.of());

        assertThat(provider.name()).isEqualTo(WhatsAppNotificationProperties.WAHA);
    }
}

package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.QrCode;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.SessionSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class WahaSessionClientTest {

    private static final String BASE_URL = "http://waha.local";
    private static final String SESSION = "oficina";

    private MockRestServiceServer server;
    private WahaSessionClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder =
                RestClient.builder().baseUrl(BASE_URL).defaultHeader("X-Api-Key", "secret");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new WahaSessionClient(builder.build(), SESSION);
    }

    @Test
    void shouldReadWorkingSession_whenWahaReportsWorking() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Api-Key", "secret"))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"WORKING",\
                                "me":{"id":"5511987654321@c.us","pushName":"Oficina"}}
                                """,
                                MediaType.APPLICATION_JSON));

        SessionSnapshot snapshot = client.snapshot();

        assertThat(snapshot.status()).isEqualTo(SessionSnapshot.WORKING);
        assertThat(snapshot.phone()).isEqualTo("5511987654321");
        assertThat(snapshot.isConnected()).isTrue();
        server.verify();
    }

    @Test
    void shouldReadSessionWithoutPhone_whenWahaHasNoConnectedAccount() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"SCAN_QR_CODE","me":null}
                                """,
                                MediaType.APPLICATION_JSON));

        SessionSnapshot snapshot = client.snapshot();

        assertThat(snapshot.status()).isEqualTo(SessionSnapshot.SCAN_QR_CODE);
        assertThat(snapshot.phone()).isNull();
        assertThat(snapshot.isConnected()).isFalse();
    }

    @Test
    void shouldTreatUnknownSessionAsStopped_whenWahaAnswers404() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.snapshot()).isEqualTo(SessionSnapshot.stopped());
    }

    @Test
    void shouldReportUnavailable_whenWahaFails() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(withServerError());

        assertThat(client.snapshot().status()).isEqualTo(SessionSnapshot.UNAVAILABLE);
    }

    @Test
    void shouldStartSession_whenWahaAcceptsStart() {
        expectCurrentStatus("SCAN_QR_CODE");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"STARTING"}
                                """,
                                MediaType.APPLICATION_JSON));

        SessionSnapshot snapshot = client.start();

        assertThat(snapshot.status()).isEqualTo("STARTING");
        server.verify();
    }

    @Test
    void shouldCreateSession_whenStartAnswers404() {
        expectUnknownSession();
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE_URL + "/api/sessions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(
                        content()
                                .json(
                                        """
                                        {"name":"oficina","start":true}
                                        """,
                                        JsonCompareMode.STRICT))
                .andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"STARTING"}
                                """,
                                MediaType.APPLICATION_JSON));

        SessionSnapshot snapshot = client.start();

        assertThat(snapshot.status()).isEqualTo("STARTING");
        server.verify();
    }

    @Test
    void shouldReportUnavailable_whenStartFails() {
        expectCurrentStatus("STARTING");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andRespond(withServerError());

        assertThat(client.start().status()).isEqualTo(SessionSnapshot.UNAVAILABLE);
    }

    @Test
    void shouldReturnQrCode_whenSessionWaitsForPairing() {
        server.expect(requestTo(BASE_URL + "/api/" + SESSION + "/auth/qr"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Accept", MediaType.APPLICATION_JSON_VALUE))
                .andRespond(
                        withSuccess(
                                """
                                {"mimetype":"image/png","data":"iVBORw0KGgo="}
                                """,
                                MediaType.APPLICATION_JSON));

        assertThat(client.qrCode()).contains(new QrCode("iVBORw0KGgo=", "image/png"));
        server.verify();
    }

    @Test
    void shouldReturnEmptyQr_whenWahaHasNoQrCode() {
        server.expect(requestTo(BASE_URL + "/api/" + SESSION + "/auth/qr"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.qrCode()).isEmpty();
    }

    @Test
    void shouldLogoutAndStop_whenDisconnecting() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/logout"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.OK));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/stop"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.OK));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"STOPPED"}
                                """,
                                MediaType.APPLICATION_JSON));

        SessionSnapshot snapshot = client.logout();

        assertThat(snapshot.status()).isEqualTo(SessionSnapshot.STOPPED);
        server.verify();
    }

    @Test
    void shouldStillReadStatus_whenStopFailsAfterLogout() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/logout"))
                .andRespond(withStatus(HttpStatus.OK));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/stop"))
                .andRespond(withServerError());
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"STOPPED"}
                                """,
                                MediaType.APPLICATION_JSON));

        assertThat(client.logout().status()).isEqualTo(SessionSnapshot.STOPPED);
        server.verify();
    }

    @Test
    void shouldReadSnapshot_whenStartAnswersConflict() {
        expectCurrentStatus("WORKING");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"WORKING"}
                                """,
                                MediaType.APPLICATION_JSON));

        assertThat(client.start().status()).isEqualTo(SessionSnapshot.WORKING);
        server.verify();
    }

    @Test
    void shouldReportUnavailable_whenStartIsUnauthorized() {
        expectCurrentStatus("SCAN_QR_CODE");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThat(client.start().status()).isEqualTo(SessionSnapshot.UNAVAILABLE);
        server.verify();
    }

    @Test
    void shouldReadSnapshot_whenLogoutAnswersUnprocessable() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/logout"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(
                        withSuccess(
                                """
                                {"name":"oficina","status":"STOPPED"}
                                """,
                                MediaType.APPLICATION_JSON));

        assertThat(client.logout().status()).isEqualTo(SessionSnapshot.STOPPED);
        server.verify();
    }

    @Test
    void shouldRestartSession_whenSessionFailed() {
        expectCurrentStatus("FAILED");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/restart"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED));
        expectCurrentStatus("SCAN_QR_CODE");

        assertThat(client.start().status()).isEqualTo(SessionSnapshot.SCAN_QR_CODE);
        server.verify();
    }

    @Test
    void shouldRestartSession_whenSessionStopped() {
        expectCurrentStatus("STOPPED");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/restart"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED));
        expectCurrentStatus("STARTING");

        assertThat(client.start().status()).isEqualTo("STARTING");
        server.verify();
    }

    @Test
    void shouldNotRestart_whenSessionIsWorking() {
        expectCurrentStatus("WORKING");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED));
        expectCurrentStatus("WORKING");

        assertThat(client.start().status()).isEqualTo(SessionSnapshot.WORKING);
        server.verify();
    }

    @Test
    void shouldFallBackToStart_whenStateLookupFails() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andRespond(withServerError());
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/start"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED));
        expectCurrentStatus("STARTING");

        assertThat(client.start().status()).isEqualTo("STARTING");
        server.verify();
    }

    @Test
    void shouldReportUnavailable_whenRestartFails() {
        expectCurrentStatus("FAILED");
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION + "/restart"))
                .andRespond(withServerError());

        assertThat(client.start().status()).isEqualTo(SessionSnapshot.UNAVAILABLE);
    }

    private void expectCurrentStatus(String status) {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andExpect(method(HttpMethod.GET))
                .andRespond(
                        withSuccess(
                                "{\"name\":\"oficina\",\"status\":\"" + status + "\"}",
                                MediaType.APPLICATION_JSON));
    }

    private void expectUnknownSession() {
        server.expect(requestTo(BASE_URL + "/api/sessions/" + SESSION))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
    }
}

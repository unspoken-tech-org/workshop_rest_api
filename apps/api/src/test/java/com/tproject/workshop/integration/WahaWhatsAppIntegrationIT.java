package com.tproject.workshop.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.equalTo;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.WahaStubServer;
import com.tproject.workshop.notification.whatsapp.WhatsAppDeliveryException;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProvider;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * End-to-end coverage of the WAHA integration against an in-memory WAHA (no internet, no real
 * WhatsApp): the production adapters ({@link
 * com.tproject.workshop.notification.whatsapp.WahaWhatsAppNotificationProvider} and {@link
 * com.tproject.workshop.notification.whatsapp.WahaSessionClient}) talk HTTP to the stub, so the
 * tests assert the wire contract (method, path, {@code X-Api-Key}, JSON body) and the responses the
 * endpoints expose.
 *
 * <p>This is the only integration test with automatic WhatsApp enabled, which gives it its own
 * Spring context (the rest of the suite runs with the provider disabled).
 */
class WahaWhatsAppIntegrationIT extends AbstractIntegrationTest {

    private static final String SESSION = "oficina";
    private static final String WAHA_API_KEY = "local-test-key";
    private static final String SESSION_PATH = "/api/sessions/" + SESSION;
    private static final String SEND_TEXT_PATH = "/api/sendText";
    private static final String CHECK_EXISTS_PATH = "/api/contacts/check-exists";
    private static final String QR_PATH = "/api/" + SESSION + "/auth/qr";

    private static final WahaStubServer WAHA = WahaStubServer.start();

    @Autowired private ApplicationContext context;

    @DynamicPropertySource
    static void wahaProperties(DynamicPropertyRegistry registry) {
        registry.add("workshop.notifications.whatsapp.enabled", () -> true);
        registry.add("workshop.notifications.whatsapp.provider", () -> "waha");
        registry.add("workshop.notifications.whatsapp.waha.base-url", WAHA::baseUrl);
        registry.add("workshop.notifications.whatsapp.waha.session", () -> SESSION);
        registry.add("workshop.notifications.whatsapp.waha.api-key", () -> WAHA_API_KEY);
    }

    @AfterAll
    static void stopStub() {
        WAHA.close();
    }

    @BeforeEach
    void seedApiKeys() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        fixtures.serviceApiKey();
        WAHA.reset();
    }

    @Test
    @DisplayName("Sends the text with X-Api-Key and the session/chatId/text payload")
    void shouldSendText_withApiKeyAndPayload() {
        WAHA.respond("POST", SEND_TEXT_PATH, HttpStatus.CREATED.value());

        wahaProvider().send("(11) 98765-4321", "Olá");

        assertThat(WAHA.requestsTo(CHECK_EXISTS_PATH))
                .singleElement()
                .satisfies(check -> {
                    assertThat(check.method()).isEqualTo("GET");
                    assertThat(check.apiKey()).isEqualTo(WAHA_API_KEY);
                });
        WahaStubServer.Request request = WAHA.lastRequest();
        assertThat(request).isNotNull();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo(SEND_TEXT_PATH);
        assertThat(request.apiKey()).isEqualTo(WAHA_API_KEY);
        Map<String, Object> payload = JsonPath.from(request.body()).getMap("$");
        assertThat(payload)
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of(
                                "session", SESSION,
                                "chatId", "5511987654321@c.us",
                                "text", "Olá"));
    }

    @Test
    @DisplayName(
            "Sends to the chatId check-exists resolves (number registered without the 9th digit)")
    void shouldSendToResolvedChatId_whenNumberIsRegisteredWithoutNinthDigit() {
        WAHA.respond(
                "GET",
                CHECK_EXISTS_PATH,
                HttpStatus.OK.value(),
                """
                {"numberExists":true,"chatId":"554499019787@c.us"}
                """);

        wahaProvider().send("44999019787", "Olá");

        assertThat(WAHA.requestsTo(SEND_TEXT_PATH))
                .singleElement()
                .satisfies(request ->
                        assertThat(JsonPath.from(request.body()).getString("chatId"))
                                .isEqualTo("554499019787@c.us"));
    }

    @Test
    @DisplayName("Does not send when the number is not on WhatsApp")
    void shouldNotSend_whenNumberIsNotOnWhatsApp() {
        WAHA.respond(
                "GET",
                CHECK_EXISTS_PATH,
                HttpStatus.OK.value(),
                """
                {"numberExists":false,"chatId":null}
                """);

        assertThatThrownBy(() -> wahaProvider().send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
        assertThat(WAHA.requestsTo(SEND_TEXT_PATH)).isEmpty();
    }

    @Test
    @DisplayName("Does not send when check-exists fails")
    void shouldNotSend_whenCheckExistsFails() {
        WAHA.respond("GET", CHECK_EXISTS_PATH, HttpStatus.BAD_GATEWAY.value(), "{}");

        assertThatThrownBy(() -> wahaProvider().send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
        assertThat(WAHA.requestsTo(SEND_TEXT_PATH)).isEmpty();
    }

    @Test
    @DisplayName("Fails the delivery when WAHA answers 5xx")
    void shouldThrowDeliveryException_whenWahaAnswersServerError() {
        WAHA.respond("POST", SEND_TEXT_PATH, HttpStatus.INTERNAL_SERVER_ERROR.value(), "{}");

        assertThatThrownBy(() -> wahaProvider().send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
    }

    @Test
    @DisplayName("Fails the delivery when WAHA answers 4xx")
    void shouldThrowDeliveryException_whenWahaAnswersClientError() {
        WAHA.respond("POST", SEND_TEXT_PATH, HttpStatus.UNAUTHORIZED.value(), "{}");

        assertThatThrownBy(() -> wahaProvider().send("11987654321", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
    }

    @Test
    @DisplayName("Does not reach WAHA when the phone cannot be normalized")
    void shouldThrowDeliveryException_whenPhoneIsInvalid() {
        assertThatThrownBy(() -> wahaProvider().send("123", "Olá"))
                .isInstanceOf(WhatsAppDeliveryException.class);
        assertThat(WAHA.requests()).isEmpty();
    }

    @Test
    @DisplayName("GET /status reports the WAHA session as connected to ADMIN")
    void shouldReportWorkingSession_whenWahaIsConnected() {
        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/whatsapp-sessions/status")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getBoolean("enabled")).isTrue();
        assertThat(body.getString("provider")).isEqualTo("waha");
        assertThat(body.getBoolean("connected")).isTrue();
        assertThat(body.getString("status")).isEqualTo("WORKING");
        assertThat(body.getString("session")).isEqualTo(SESSION);
        assertThat(body.getString("phone")).isEqualTo("5511987654321");

        assertThat(WAHA.requestsTo(SESSION_PATH))
                .singleElement()
                .satisfies(request -> {
                    assertThat(request.method()).isEqualTo("GET");
                    assertThat(request.apiKey()).isEqualTo(WAHA_API_KEY);
                });
    }

    @Test
    @DisplayName("GET /status is also available to the SERVICE role")
    void shouldReportWorkingSession_whenServiceReadsStatus() {
        given().spec(getServiceAuthenticatedSpec())
                .when()
                .get("/v1/whatsapp-sessions/status")
                .then()
                .statusCode(HttpStatus.OK.value())
                .body("enabled", equalTo(true))
                .body("status", equalTo("WORKING"));
    }

    @Test
    @DisplayName("POST /session/start asks WAHA to start the session and returns the new state")
    void shouldStartSession_whenPostingSessionStart() {
        WAHA.respond(
                "GET",
                SESSION_PATH,
                HttpStatus.OK.value(),
                """
                {"status":"STARTING"}
                """);

        JsonPath body =
                given().spec(getServiceAuthenticatedSpec())
                        .when()
                        .post("/v1/whatsapp-sessions/start")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getString("status")).isEqualTo("STARTING");
        assertThat(WAHA.requestsTo(SESSION_PATH + "/start"))
                .singleElement()
                .satisfies(request -> assertThat(request.method()).isEqualTo("POST"));
    }

    @Test
    @DisplayName("POST /session/start restarts a FAILED WAHA session instead of starting it")
    void shouldRestartSession_whenWahaSessionFailed() {
        WAHA.respond(
                "GET",
                SESSION_PATH,
                HttpStatus.OK.value(),
                """
                {"status":"FAILED"}
                """);

        given().spec(getServiceAuthenticatedSpec())
                .when()
                .post("/v1/whatsapp-sessions/start")
                .then()
                .statusCode(HttpStatus.OK.value());

        assertThat(WAHA.requestsTo(SESSION_PATH + "/restart"))
                .singleElement()
                .satisfies(request -> assertThat(request.method()).isEqualTo("POST"));
        assertThat(WAHA.requestsTo(SESSION_PATH + "/start")).isEmpty();
    }

    @Test
    @DisplayName("GET /qr returns the pairing image while the session waits for the scan")
    void shouldReturnQrCode_whenSessionWaitsForPairing() {
        WAHA.respond(
                "GET",
                SESSION_PATH,
                HttpStatus.OK.value(),
                """
                {"status":"SCAN_QR_CODE"}
                """);

        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/whatsapp-sessions/qr")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getString("status")).isEqualTo("SCAN_QR_CODE");
        assertThat(body.getString("qrCodeBase64")).isEqualTo("iVBORw0KGgo=");
        assertThat(body.getString("mimeType")).isEqualTo("image/png");
        assertThat(WAHA.requestsTo(QR_PATH))
                .singleElement()
                .satisfies(request -> assertThat(request.apiKey()).isEqualTo(WAHA_API_KEY));
    }

    @Test
    @DisplayName("POST /logout logs out, stops the session and reports it stopped")
    void shouldLogoutAndStop_whenPostingLogout() {
        WAHA.respond(
                "GET",
                SESSION_PATH,
                HttpStatus.OK.value(),
                """
                {"status":"STOPPED"}
                """);

        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .post("/v1/whatsapp-sessions/logout")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getString("status")).isEqualTo("STOPPED");
        assertThat(body.getBoolean("connected")).isFalse();
        assertThat(WAHA.requestsTo(SESSION_PATH + "/logout")).hasSize(1);
        assertThat(WAHA.requestsTo(SESSION_PATH + "/stop")).hasSize(1);
    }

    private WhatsAppNotificationProvider wahaProvider() {
        return context.getBean("whatsAppNotificationProvider", WhatsAppNotificationProvider.class);
    }
}

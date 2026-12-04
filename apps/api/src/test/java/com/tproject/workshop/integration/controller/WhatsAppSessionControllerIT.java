package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import com.tproject.workshop.config.security.RsaKeyProperties;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.jsonwebtoken.Jwts;
import io.restassured.path.json.JsonPath;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * WhatsApp session endpoints in the default (automatic WhatsApp disabled) test context: the API
 * answers every operation with {@code DISABLED} and never touches a provider, while Spring Security
 * still requires an ADMIN or SERVICE identity.
 */
class WhatsAppSessionControllerIT extends AbstractIntegrationTest {

    private static final String BASE_PATH = "/v1/whatsapp-sessions";
    private static final String STATUS_PATH = BASE_PATH + "/status";
    private static final String START_PATH = BASE_PATH + "/start";
    private static final String QR_PATH = BASE_PATH + "/qr";
    private static final String LOGOUT_PATH = BASE_PATH + "/logout";

    @Autowired private ApplicationContext context;

    @Autowired private RsaKeyProperties rsaKeyProperties;

    private long adminApiKeyId;

    @BeforeEach
    void seedApiKeys() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        adminApiKeyId = fixtures.adminApiKey();
        fixtures.serviceApiKey();
    }

    static Stream<Arguments> protectedRoutes() {
        return Stream.of(
                Arguments.of("GET", STATUS_PATH),
                Arguments.of("POST", START_PATH),
                Arguments.of("GET", QR_PATH),
                Arguments.of("POST", LOGOUT_PATH));
    }

    @ParameterizedTest(name = "{0} {1} without a token")
    @MethodSource("protectedRoutes")
    @DisplayName("Rejects the WhatsApp session routes without JWT")
    void shouldReturn401_whenNoJwt(String method, String path) {
        given().spec(SPEC)
                .when()
                .request(method, path)
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value())
                .body("code", equalTo("authentication.required"));
    }

    @ParameterizedTest(name = "{0} {1} with an unauthorized role")
    @MethodSource("protectedRoutes")
    @DisplayName("Rejects the WhatsApp session routes for an authenticated role without permission")
    void shouldReturn403_whenJwtRoleIsNotAllowed(String method, String path) {
        given().spec(SPEC)
                .header("Authorization", "Bearer " + guestToken())
                .when()
                .request(method, path)
                .then()
                .statusCode(HttpStatus.FORBIDDEN.value())
                .body("code", equalTo("auth.access.denied"));
    }

    @Test
    @DisplayName("Reports DISABLED for ADMIN while automatic WhatsApp is off")
    void shouldReportDisabled_whenNoopProviderReceivesAdminStatus() {
        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get(STATUS_PATH)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getBoolean("enabled")).isFalse();
        assertThat(body.getString("provider")).isEqualTo("noop");
        assertThat(body.getBoolean("connected")).isFalse();
        assertThat(body.getString("status")).isEqualTo("DISABLED");
        assertThat(body.getString("phone")).isNull();
    }

    @Test
    @DisplayName("SERVICE can read the status but gets DISABLED as well")
    void shouldReportDisabled_whenNoopProviderReceivesServiceStatus() {
        given().spec(getServiceAuthenticatedSpec())
                .when()
                .get(STATUS_PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .body("status", equalTo("DISABLED"))
                .body("connected", equalTo(false));
    }

    @Test
    @DisplayName("Keeps every operation DISABLED while automatic WhatsApp is off")
    void shouldAnswerDisabled_whenNoopProviderReceivesSessionOperations() {
        given().spec(getAuthenticatedSpec())
                .when()
                .post(START_PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .body("status", equalTo("DISABLED"))
                .body("enabled", equalTo(false));

        given().spec(getAuthenticatedSpec())
                .when()
                .get(QR_PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .body("status", equalTo("DISABLED"))
                .body("qrCodeBase64", nullValue())
                .body("mimeType", nullValue());

        given().spec(getAuthenticatedSpec())
                .when()
                .post(LOGOUT_PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .body("status", equalTo("DISABLED"))
                .body("connected", equalTo(false));
    }

    private String guestToken() {
        Instant now = Instant.now();
        return Jwts.builder()
                .header()
                .type("JWT")
                .and()
                .subject("guest_user")
                .issuer("workshop-api")
                .audience()
                .add("workshop-api")
                .and()
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .id(UUID.randomUUID().toString())
                .claim("apiKeyId", adminApiKeyId)
                .claim("tv", currentTokenVersion())
                .claim("roles", List.of("ROLE_GUEST"))
                .signWith(rsaKeyProperties.privateKey(), Jwts.SIG.RS256)
                .compact();
    }

    private long currentTokenVersion() {
        return jdbcTemplate.queryForObject(
                "SELECT token_version FROM api_keys WHERE id = ?", Long.class, adminApiKeyId);
    }
}

package com.tproject.workshop.integration.security;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetailsService;

/** Contract tests for the exposed Actuator surface and its authorization. */
class ObservabilityActuatorIT extends AbstractIntegrationTest {

    private static final String SCRAPE_USER = "metrics-scraper";
    // Matches the bcrypt hash configured only in application-test.yml.
    private static final String SCRAPE_PASSWORD = "test-only-metrics-scrape-password";

    @Autowired private ApplicationContext applicationContext;

    @BeforeEach
    void seedApiKeys() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, applicationContext);
        fixtures.adminApiKey();
        fixtures.serviceApiKey();
    }

    // The default user would log its generated password at startup.
    @Test
    void shouldNotRegisterDefaultUserDetailsService() {
        assertThat(applicationContext.getBeansOfType(UserDetailsService.class)).isEmpty();
    }

    @Test
    void shouldKeepOnlyHealthPublic() {
        given().spec(SPEC)
                .when()
                .get("/actuator/health")
                .then()
                .statusCode(HttpStatus.OK.value())
                .body(containsString("\"status\""));

        given().spec(SPEC)
                .when()
                .get("/actuator/info")
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());

        // An authenticated role without permission gets 403, not 401 (R19).
        given().spec(getServiceAuthenticatedSpec())
                .when()
                .get("/actuator/info")
                .then()
                .statusCode(HttpStatus.FORBIDDEN.value())
                .body(containsString("auth.access.denied"));
    }

    @Test
    void shouldAllowPrometheusOnlyForScrapeIdentity() {
        given().spec(SPEC)
                .auth()
                .preemptive()
                .basic(SCRAPE_USER, SCRAPE_PASSWORD)
                .when()
                .get("/actuator/prometheus")
                .then()
                .statusCode(HttpStatus.OK.value())
                .body(containsString("# HELP"))
                .body(containsString("http_server_requests_seconds_bucket"));
    }

    @Test
    void shouldDenyPrometheusWithoutValidScrapeCredential() {
        given().spec(SPEC)
                .when()
                .get("/actuator/prometheus")
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());

        given().spec(SPEC)
                .auth()
                .preemptive()
                .basic(SCRAPE_USER, "wrong-password")
                .when()
                .get("/actuator/prometheus")
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());

        // An admin session is not a scrape identity (least privilege).
        given().spec(getAuthenticatedSpec())
                .when()
                .get("/actuator/prometheus")
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());
    }
}

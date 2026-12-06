package com.tproject.workshop.integration.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * SpringDoc is off by default (application.yml) and only the local profile turns it on, so the test
 * profile mirrors QA and PRD: no public OpenAPI or Swagger UI.
 */
class SpringDocDisabledIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;

    @BeforeEach
    void seedApiKey() {
        new IntegrationFixtures(jdbcTemplate, context).adminApiKey();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/v3/api-docs",
                "/v3/api-docs/swagger-config",
                "/swagger-ui.html",
                "/swagger-ui/index.html"
            })
    void shouldNotExposeSpringDocAnonymously(String path) {
        given().spec(SPEC).when().get(path).then().statusCode(HttpStatus.UNAUTHORIZED.value());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/v3/api-docs", "/swagger-ui.html"})
    void shouldNotServeSpringDocToAuthenticatedClients(String path) {
        given().spec(getAuthenticatedSpec())
                .when()
                .get(path)
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value())
                .body("code", equalTo("authentication.required"));
    }
}

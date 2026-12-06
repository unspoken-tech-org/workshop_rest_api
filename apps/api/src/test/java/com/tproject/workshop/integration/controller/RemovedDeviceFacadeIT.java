package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * The legacy {@code /v1/device/*} and {@code /v1/device-statistics} facade is gone: the routes no
 * longer exist, so an authenticated request answers the application's standard 404 instead of
 * reaching a controller. There is no redirect, no 410 and no compatibility shim.
 */
class RemovedDeviceFacadeIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;

    @ParameterizedTest(name = "{0} {1} answers 404")
    @CsvSource({
        "GET,/v1/device",
        "GET,/v1/device/1",
        "GET,/v1/device-statistics",
        "POST,/v1/device/filter",
        "POST,/v1/device/search",
        "POST,/v1/device/create",
        "PUT,/v1/device/update"
    })
    @DisplayName("Removed facade routes answer the standard 404")
    void shouldAnswer404_whenCallingARemovedFacadeRoute(String method, String path) {
        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .request(method, path)
                        .then()
                        .statusCode(HttpStatus.NOT_FOUND.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getInt("status")).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName("Authentication still runs before routing: no JWT is 401, not 404")
    void shouldAnswer401_whenCallingARemovedFacadeRouteWithoutJwt() {
        given().spec(SPEC)
                .when()
                .get("/v1/device/1")
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    @DisplayName("The service order routes that replaced the facade are still there")
    void shouldKeepServiceOrderRoutes_whenTheFacadeIsRemoved() {
        given().spec(getAuthenticatedSpec())
                .when()
                .get("/v1/service-orders")
                .then()
                .statusCode(HttpStatus.OK.value());
        given().spec(getAuthenticatedSpec())
                .when()
                .get("/v1/service-orders/statistics")
                .then()
                .statusCode(HttpStatus.OK.value());
    }

    @BeforeEach
    void seed() {
        new IntegrationFixtures(jdbcTemplate, context).adminApiKey();
    }
}

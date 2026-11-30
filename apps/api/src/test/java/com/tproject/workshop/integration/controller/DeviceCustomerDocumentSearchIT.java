package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * The device filters accept the customer document, which may now be a CPF or a CNPJ (numeric or
 * alphanumeric). The value is normalized to {@code [0-9A-Z]} before reaching the SQL.
 */
class DeviceCustomerDocumentSearchIT extends AbstractIntegrationTest {

    private static final String CUSTOMER_PATH = "/v1/customer";
    private static final String DEVICE_FILTER_PATH = "/v1/device/filter";
    private static final String DEVICE_SEARCH_PATH = "/v1/device/search";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
    }

    @ParameterizedTest(name = "finds devices of the customer with document {0}")
    @CsvSource(
            delimiter = '|',
            value = {
                "11.222.333/0001-81",
                "11222333000181",
                "12.ABC.345/01DE-35",
                "12abc34501de35",
                "529.982.247-25"
            })
    @DisplayName("Filters devices by a formatted CPF/CNPJ")
    void shouldFindDevices_whenFilteringByCustomerDocument(String document) {
        int customerId = createCustomer(document, "11999990020");
        int deviceId =
                fixtures.device(
                        customerId,
                        fixtures.anyBrandModelType(),
                        fixtures.technician("Tecnico Documento", "44999990000"),
                        "NOVO");

        JsonPath filtered = post(DEVICE_FILTER_PATH, Map.of("customerCpf", document));
        JsonPath searched = post(DEVICE_SEARCH_PATH, Map.of("customerCpf", document));

        assertThat(filtered.getList("content.deviceId", Integer.class)).containsExactly(deviceId);
        assertThat(filtered.getInt("totalElements")).isEqualTo(1);
        assertThat(searched.getList("content.deviceId", Integer.class)).containsExactly(deviceId);
        assertThat(searched.getInt("totalElements")).isEqualTo(1);
    }

    @ParameterizedTest(name = "does not find the device with document {0}")
    @CsvSource(
            delimiter = '|',
            value = {"11111111111", "12ABC34501DE36", "00000000000"})
    @DisplayName("Does not match another customer document")
    void shouldNotFindDevices_whenDocumentDoesNotMatch(String document) {
        createCustomer("12.ABC.345/01DE-35", "11999990020");
        fixtures.device(
                createCustomer("11.222.333/0001-81", "11999990021"),
                fixtures.anyBrandModelType(),
                fixtures.technician("Tecnico Documento", "44999990001"),
                "NOVO");

        JsonPath filtered = post(DEVICE_FILTER_PATH, Map.of("customerCpf", document));

        assertThat(filtered.getList("content.deviceId", Integer.class)).isEmpty();
        assertThat(filtered.getInt("totalElements")).isZero();
    }

    private int createCustomer(String document, String phoneNumber) {
        Map<String, Object> phone = new HashMap<>();
        phone.put("number", phoneNumber);
        phone.put("name", "Celular");
        phone.put("isPrimary", true);

        Map<String, Object> body = new HashMap<>();
        body.put("name", "Cliente Busca Aparelho");
        body.put("cpf", document);
        body.put("gender", "masculino");
        body.put("email", "busca_aparelho@example.com");
        body.put("phones", new ArrayList<>(List.of(phone)));

        return given().spec(getAuthenticatedSpec())
                .body(body)
                .post(CUSTOMER_PATH)
                .then()
                .statusCode(HttpStatus.CREATED.value())
                .extract()
                .jsonPath()
                .getInt("customerId");
    }

    private JsonPath post(String path, Map<String, Object> body) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .post(path)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }
}

package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * D-15: the customer list card shows how many devices the customer has, how many orders are open
 * and the date of the last visit. The aggregates are read in the same query as the list (no N+1).
 */
class CustomerListActivityIT extends AbstractIntegrationTest {

    private static final String SEARCH_PATH = "/v1/customer/search";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int brandModelTypeId;
    private int technicianId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        brandModelTypeId = fixtures.anyBrandModelType();
        technicianId = fixtures.technician("Tecnico Atividade", "44999990000");
    }

    @Test
    @DisplayName("Counts devices, open orders and the last visit for each customer")
    void shouldExposeActivityAggregates_whenListingCustomers() {
        int withActivity =
                fixtures.customer(
                        "Cliente Com Atividade",
                        "31781477051",
                        "masculino",
                        "atividade@example.com");
        int deliveredWithoutDeparture =
                fixtures.customer(
                        "Cliente Entregue Sem Saida",
                        "46203912042",
                        "masculino",
                        "entregue@example.com");
        int withoutDevices =
                fixtures.customer(
                        "Cliente Sem Aparelho",
                        "48541376060",
                        "feminino",
                        "semaparelho@example.com");
        int deliveredWithoutDates =
                fixtures.customer(
                        "Cliente Entregue Sem Datas",
                        "75386544020",
                        "feminino",
                        "semdatas@example.com");

        int firstDevice = customerDevice(withActivity);
        int secondDevice = customerDevice(withActivity);
        order(
                withActivity,
                firstDevice,
                "ENTREGUE",
                "2026-01-05 09:00:00",
                "2026-01-10 15:00:00",
                "2026-01-10 15:00:00");
        order(withActivity, firstDevice, "NOVO", "2026-03-01 09:00:00", null, null);
        order(
                withActivity,
                secondDevice,
                "DESCARTADO",
                "2026-02-01 08:00:00",
                null,
                "2026-02-02 10:00:00");

        order(
                deliveredWithoutDeparture,
                customerDevice(deliveredWithoutDeparture),
                "ENTREGUE",
                "2025-12-01 10:00:00",
                null,
                "2026-01-15 10:00:00");

        order(
                deliveredWithoutDates,
                customerDevice(deliveredWithoutDates),
                "ENTREGUE",
                "2026-02-20 11:00:00",
                null,
                null);

        JsonPath activity = searchById(withActivity);
        JsonPath delivered = searchById(deliveredWithoutDeparture);
        JsonPath empty = searchById(withoutDevices);
        JsonPath noDates = searchById(deliveredWithoutDates);

        assertThat(activity.getInt("content[0].devicesCount")).isEqualTo(2);
        assertThat(activity.getInt("content[0].openOrdersCount")).isEqualTo(1);
        assertThat(activity.getString("content[0].lastVisitDate")).startsWith("2026-03-01T09:00");

        assertThat(delivered.getInt("content[0].devicesCount")).isEqualTo(1);
        assertThat(delivered.getInt("content[0].openOrdersCount")).isZero();
        assertThat(delivered.getString("content[0].lastVisitDate")).startsWith("2026-01-15T10:00");

        assertThat(empty.getInt("content[0].devicesCount")).isZero();
        assertThat(empty.getInt("content[0].openOrdersCount")).isZero();
        assertThat(empty.getString("content[0].lastVisitDate")).isNull();

        assertThat(noDates.getInt("content[0].devicesCount")).isEqualTo(1);
        // A legacy ENTREGUE row without closed_at falls in the open bucket by definition (D-15).
        assertThat(noDates.getInt("content[0].openOrdersCount")).isEqualTo(1);
        assertThat(noDates.getString("content[0].lastVisitDate")).startsWith("2026-02-20T11:00");
    }

    @Test
    @DisplayName("Returns the customer notes in the lookup by AP code and by OS code")
    void shouldReturnNotesInLookup_whenMatchingByDeviceOrOrder() {
        int customerId =
                fixtures.customer(
                        "Cliente Com Observação", "31781477051", "masculino", "obs@example.com");
        String notes = "Só retira à tarde";
        jdbcTemplate.update("UPDATE customers SET notes = ? WHERE id = ?", notes, customerId);
        int customerDeviceId = customerDevice(customerId);
        int orderId =
                order(customerId, customerDeviceId, "NOVO", "2026-04-01 10:00:00", null, null);

        JsonPath byDevice = lookup("AP-" + customerDeviceId);
        JsonPath byOrder = lookup("OS-" + orderId);

        assertThat(byDevice.getString("content[0].notes")).isEqualTo(notes);
        assertThat(byDevice.getString("content[0].matchedBy")).isEqualTo("DEVICE");
        assertThat(byOrder.getString("content[0].notes")).isEqualTo(notes);
        assertThat(byOrder.getString("content[0].matchedBy")).isEqualTo("ORDER");
    }

    @Test
    @DisplayName("Keeps the aggregates zeroed for a customer without devices")
    void shouldReturnZeroedAggregates_whenCustomerHasNoDevices() {
        int customerId =
                fixtures.customer(
                        "Cliente Sem Aparelho",
                        "31781477051",
                        "masculino",
                        "semaparelho@example.com");

        JsonPath body = searchById(customerId);

        assertThat(body.getInt("totalElements")).isEqualTo(1);
        assertThat(body.getInt("content[0].devicesCount")).isZero();
        assertThat(body.getInt("content[0].openOrdersCount")).isZero();
        assertThat(body.getString("content[0].lastVisitDate")).isNull();
    }

    private int customerDevice(int customerId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO customer_devices (id_customer, id_brand_model_type, color_ids)"
                        + " VALUES (?, ?, '{}'::int[]) RETURNING id",
                Integer.class,
                customerId,
                brandModelTypeId);
    }

    private int order(
            int customerId,
            int customerDeviceId,
            String status,
            String entryDate,
            String departureDate,
            String closedAt) {
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO devices (id_customer, id_customer_device, id_brand_model_type,
                    id_technician, device_status, entry_date, departure_date, closed_at, problem,
                    budget_fee, service_value, has_urgency, is_revision, color_ids)
                VALUES (?, ?, ?, ?, ?, ?::timestamp, ?::timestamp, ?::timestamp, 'OS de teste',
                    0.00, 0.00, false, false, '{}'::int[])
                RETURNING id
                """,
                Integer.class,
                customerId,
                customerDeviceId,
                brandModelTypeId,
                technicianId,
                status,
                entryDate,
                departureDate,
                closedAt);
    }

    private JsonPath searchById(int customerId) {
        return given().spec(getAuthenticatedSpec())
                .body(Map.of("id", customerId))
                .post(SEARCH_PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }

    private JsonPath lookup(String query) {
        return given().spec(getAuthenticatedSpec())
                .queryParam("q", query)
                .get("/v1/customers/lookup")
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }
}

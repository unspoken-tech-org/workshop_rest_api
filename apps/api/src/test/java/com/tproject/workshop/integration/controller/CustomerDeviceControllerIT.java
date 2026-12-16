package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * Integration tests for Feature 24 phase 2c ({@code /v1/customer-devices} and {@code
 * /v1/customers/lookup}), without JSON snapshots.
 */
class CustomerDeviceControllerIT extends AbstractIntegrationTest {

    private static final String ENTRY_LOCAL = "2026-09-08T09:56:00";
    private static final String DEPARTURE_LOCAL = "2026-09-10T21:30:00";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int customerId;
    private int technicianId;
    private int brandModelTypeId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        customerId = fixtures.customer("Aparelho Cliente");
        technicianId = fixtures.technician("Aparelho Tech", "T020");
        brandModelTypeId = fixtures.anyBrandModelType();
    }

    @Test
    @DisplayName("POST and PATCH /v1/customer-devices create and update physical device")
    void shouldCreateAndUpdateCustomerDevice() {
        Map<String, Object> createBody =
                Map.of(
                        "customerId",
                        customerId,
                        "typeBrandModel",
                        Map.of("type", "Furadeira", "brand", "Bosch", "model", "GSB 550"),
                        "colors",
                        List.of("azul"),
                        "serialNumber",
                        "SN-100",
                        "label",
                        "Furadeira principal",
                        "physicalNotes",
                        "Sem maleta");

        JsonPath created =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(createBody)
                        .when()
                        .post("/v1/customer-devices")
                        .then()
                        .statusCode(HttpStatus.CREATED.value())
                        .extract()
                        .jsonPath();

        int deviceId = created.getInt("id");
        assertThat(created.getString("code")).isEqualTo("AP-" + deviceId);
        assertThat(created.getString("serialNumber")).isEqualTo("SN-100");
        assertThat(created.getString("label")).isEqualTo("Furadeira principal");
        assertThat(created.getBoolean("disposed")).isFalse();
        assertThat(created.getBoolean("hasOpenOrder")).isFalse();

        Map<String, Object> patchBody =
                Map.of(
                        "label", "Furadeira reserva",
                        "physicalNotes", "Cabo remendado");

        JsonPath updated =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(patchBody)
                        .when()
                        .patch("/v1/customer-devices/{id}", deviceId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(updated.getString("label")).isEqualTo("Furadeira reserva");
        assertThat(updated.getString("physicalNotes")).isEqualTo("Cabo remendado");
        assertThat(updated.getString("serialNumber")).isEqualTo("SN-100");
    }

    @Test
    @DisplayName("GET /v1/customers/{customerId}/devices and GET /v1/customer-devices/{id}")
    void shouldListCustomerDevicesAndGetDetail() {
        int deliveredOrder =
                fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int deviceId = customerDeviceOf(deliveredOrder);
        Instant departure = Instant.now().minus(10, ChronoUnit.DAYS);
        jdbcTemplate.update(
                "UPDATE service_orders SET departure_date = ?, closed_at = ?, warranty_days = 90 WHERE id = ?",
                Timestamp.from(departure),
                Timestamp.from(departure),
                deliveredOrder);

        JsonPath list =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customers/{customerId}/devices", customerId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(list.getList("$")).hasSize(1);
        assertThat(list.getInt("[0].id")).isEqualTo(deviceId);
        assertThat(list.getString("[0].code")).isEqualTo("AP-" + deviceId);
        assertThat(list.getInt("[0].orderCount")).isEqualTo(1);
        assertThat(list.getBoolean("[0].inWarranty")).isTrue();
        assertThat(list.getBoolean("[0].disposed")).isFalse();
        assertThat(list.getBoolean("[0].hasOpenOrder")).isFalse();

        JsonPath detail =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customer-devices/{id}", deviceId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(detail.getInt("id")).isEqualTo(deviceId);
        assertThat(detail.getList("orders")).hasSize(1);
        assertThat(detail.getInt("orders[0].id")).isEqualTo(deliveredOrder);

        given().spec(getAuthenticatedSpec())
                .when()
                .get("/v1/customer-devices/{id}", 999999)
                .then()
                .statusCode(HttpStatus.NOT_FOUND.value());

        given().spec(getAuthenticatedSpec())
                .when()
                .get("/v1/customers/{customerId}/devices", 999999)
                .then()
                .statusCode(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName(
            "POST /v1/customer-devices/{id}/merge moves orders, records history, and copies fields")
    void shouldMergeSequentialDuplicateDevices() {
        int order1 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int order2 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int targetDevice = customerDeviceOf(order1);
        int sourceDevice = customerDeviceOf(order2);

        setOrderDates(order1, "2026-01-01 10:00:00", "2026-01-10 18:00:00");
        // Same-day re-entry must NOT be treated as overlap (strict <)
        setOrderDates(order2, "2026-01-10 14:00:00", "2026-01-20 18:00:00");
        jdbcTemplate.update(
                "UPDATE customer_devices SET label = 'Aparelho cozinha', serial_number = 'SN-XYZ' WHERE id = ?",
                sourceDevice);

        JsonPath merged =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(Map.of("sourceIds", List.of(sourceDevice)))
                        .when()
                        .post("/v1/customer-devices/{id}/merge", targetDevice)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(merged.getInt("id")).isEqualTo(targetDevice);
        assertThat(merged.getString("label")).isEqualTo("Aparelho cozinha");
        assertThat(merged.getString("serialNumber")).isEqualTo("SN-XYZ");
        assertThat(merged.getList("orders.id", Integer.class))
                .containsExactlyInAnyOrder(order1, order2);

        Integer remainingSource =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM customer_devices WHERE id = ?",
                        Integer.class,
                        sourceDevice);
        assertThat(remainingSource).isZero();

        Integer historyCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM service_order_history WHERE id_service_order = ? AND field_name = 'customer_device' AND old_value = ? AND new_value = ?",
                        Integer.class,
                        order2,
                        String.valueOf(sourceDevice),
                        String.valueOf(targetDevice));
        assertThat(historyCount).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "POST /v1/customer-devices/{id}/merge rejects another customer, overlaps, and non-last DESCARTADO")
    void shouldRejectInvalidMerges() {
        int otherCustomer =
                fixtures.customer("Outro Cliente", "52998224725", "feminino", "outro@example.com");
        int orderTarget = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int orderOtherCustomer =
                fixtures.device(otherCustomer, brandModelTypeId, technicianId, "ENTREGUE");
        int targetDevice = customerDeviceOf(orderTarget);
        int otherDevice = customerDeviceOf(orderOtherCustomer);

        JsonPath diffCustomer =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(Map.of("sourceIds", List.of(otherDevice)))
                        .when()
                        .post("/v1/customer-devices/{id}/merge", targetDevice)
                        .then()
                        .statusCode(HttpStatus.CONFLICT.value())
                        .extract()
                        .jsonPath();
        assertThat(diffCustomer.getString("code"))
                .isEqualTo("customer-device.merge-different-customer");

        // Overlapping visits
        int overlapOrder = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int overlapDevice = customerDeviceOf(overlapOrder);
        setOrderDates(orderTarget, "2026-01-01 10:00:00", "2026-01-15 18:00:00");
        setOrderDates(overlapOrder, "2026-01-10 10:00:00", "2026-01-20 18:00:00");

        JsonPath overlapResp =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(Map.of("sourceIds", List.of(overlapDevice)))
                        .when()
                        .post("/v1/customer-devices/{id}/merge", targetDevice)
                        .then()
                        .statusCode(HttpStatus.CONFLICT.value())
                        .extract()
                        .jsonPath();
        assertThat(overlapResp.getString("code"))
                .isEqualTo("customer-device.merge-overlapping-orders");

        // DESCARTADO not last chronologically
        int disposedOrder =
                fixtures.device(customerId, brandModelTypeId, technicianId, "DESCARTADO");
        int disposedDevice = customerDeviceOf(disposedOrder);
        setOrderDates(disposedOrder, "2025-12-01 10:00:00", "2025-12-05 18:00:00");

        JsonPath disposedResp =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(Map.of("sourceIds", List.of(disposedDevice)))
                        .when()
                        .post("/v1/customer-devices/{id}/merge", targetDevice)
                        .then()
                        .statusCode(HttpStatus.CONFLICT.value())
                        .extract()
                        .jsonPath();
        assertThat(disposedResp.getString("code"))
                .isEqualTo("customer-device.merge-disposed-not-last");
    }

    @Test
    @DisplayName("Duplicate candidates on detail and paginated endpoint exclude overlapping pairs")
    void shouldSuggestDuplicateCandidatesWithoutOverlappingPairs() {
        int o1 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int o2 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int o3 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int d1 = customerDeviceOf(o1);
        int d2 = customerDeviceOf(o2);
        int d3 = customerDeviceOf(o3);

        // d1 and d2 overlap; d3 is sequential with both
        setOrderDates(o1, "2026-01-01 10:00:00", "2026-01-15 18:00:00");
        setOrderDates(o2, "2026-01-05 10:00:00", "2026-01-20 18:00:00");
        setOrderDates(o3, "2026-03-01 10:00:00", "2026-03-10 18:00:00");

        JsonPath detailD1 =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customer-devices/{id}", d1)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(detailD1.getList("duplicateCandidateIds", Integer.class)).containsExactly(d3);

        JsonPath candidatesPage =
                given().spec(getAuthenticatedSpec())
                        .queryParam("page", 0)
                        .queryParam("size", 10)
                        .when()
                        .get("/v1/customer-devices/duplicate-candidates")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(candidatesPage.getLong("totalElements")).isGreaterThanOrEqualTo(1L);
        List<Integer> groupDeviceIds =
                candidatesPage.getList("content[0].devices.id", Integer.class);
        assertThat(groupDeviceIds).containsExactly(d1, d3);
        assertThat(groupDeviceIds).doesNotContain(d2);
    }

    @Test
    @DisplayName(
            "GET /v1/customers/lookup resolves AP-XXXX, OS-XXXX, digits, text, and missing codes")
    void shouldLookupCustomersByAllModes() {
        int orderId = fixtures.device(customerId, brandModelTypeId, technicianId, "NOVO");
        int deviceId = customerDeviceOf(orderId);

        // AP-XXXX
        JsonPath byAp =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", "AP-" + deviceId)
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(byAp.getLong("totalElements")).isEqualTo(1L);
        assertThat(byAp.getInt("content[0].customerId")).isEqualTo(customerId);
        assertThat(byAp.getString("content[0].matchedBy")).isEqualTo("DEVICE");
        assertThat(byAp.getInt("content[0].matchedCustomerDeviceId")).isEqualTo(deviceId);

        // Missing AP-XXXX -> empty page (200, not 404)
        JsonPath missingAp =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", "AP-999999")
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(missingAp.getLong("totalElements")).isZero();
        assertThat(missingAp.getList("content")).isEmpty();

        // OS-XXXX
        JsonPath byOs =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", "os-" + orderId)
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(byOs.getLong("totalElements")).isEqualTo(1L);
        assertThat(byOs.getString("content[0].matchedBy")).isEqualTo("ORDER");
        assertThat(byOs.getInt("content[0].matchedServiceOrderId")).isEqualTo(orderId);
        assertThat(byOs.getInt("content[0].matchedCustomerDeviceId")).isEqualTo(deviceId);

        // Pure digits -> ORDER first
        JsonPath byDigits =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", String.valueOf(orderId))
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(byDigits.getLong("totalElements")).isGreaterThanOrEqualTo(1L);
        assertThat(byDigits.getString("content[0].matchedBy")).isEqualTo("ORDER");
        assertThat(byDigits.getInt("content[0].matchedServiceOrderId")).isEqualTo(orderId);

        // Name text
        JsonPath byText =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", "Aparelho Cliente")
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(byText.getLong("totalElements")).isGreaterThanOrEqualTo(1L);
        assertThat(byText.getString("content[0].matchedBy")).isEqualTo("CUSTOMER");
        assertThat(byText.getInt("content[0].customerId")).isEqualTo(customerId);
    }

    @Test
    @DisplayName("Lookup by digits sorts matching customers ignoring accents and case")
    void shouldSortLookupByDigitsIgnoringAccentsAndCase_whenSeveralCustomersMatch() {
        int erica = fixtures.customer("Érica Lima", "52998224725", "feminino", "erica@example.com");
        int zuleica =
                fixtures.customer(
                        "Zuleica Costa", "11144477735", "feminino", "zuleica@example.com");
        int ana = fixtures.customer("Ana Souza", "75386544020", "feminino", "ana@example.com");
        int beatriz =
                fixtures.customer(
                        "beatriz Costa", "46203912042", "feminino", "beatriz@example.com");
        fixtures.customerPhone(erica, "11987654321", true, "Celular");
        fixtures.customerPhone(zuleica, "21987654321", true, "Celular");
        fixtures.customerPhone(ana, "31987654321", true, "Celular");
        fixtures.customerPhone(beatriz, "41987654321", true, "Celular");

        JsonPath result =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", "9876543")
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(result.getLong("totalElements")).isEqualTo(4L);
        assertThat(result.getList("content.name", String.class))
                .containsExactly("Ana Souza", "beatriz Costa", "Érica Lima", "Zuleica Costa");
        assertThat(result.getList("content.customerId", Integer.class))
                .containsExactly(ana, beatriz, erica, zuleica);
    }

    @Test
    @DisplayName("Lookup by text breaks a relevance tie by the accent and case insensitive name")
    void shouldBreakLookupByTextRelevanceTie_byAccentAndCaseInsensitiveName() {
        int accented =
                fixtures.customer(
                        "Érica Lima Alves", "52998224725", "feminino", "erica.alves@example.com");
        int lower =
                fixtures.customer(
                        "erica lima Souza", "11144477735", "feminino", "erica.souza@example.com");

        JsonPath result =
                given().spec(getAuthenticatedSpec())
                        .queryParam("q", "erica lima")
                        .when()
                        .get("/v1/customers/lookup")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(result.getLong("totalElements")).isEqualTo(2L);
        assertThat(result.getList("content.name", String.class))
                .containsExactly("Érica Lima Alves", "erica lima Souza");
        assertThat(result.getList("content.customerId", Integer.class))
                .containsExactly(accented, lower);
    }

    @Test
    @DisplayName("Order dates on list, detail, and PATCH are workshop local time without offset")
    void shouldReturnOrderDatesInWorkshopLocalTimeWithoutOffset() {
        int orderId = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int deviceId = customerDeviceOf(orderId);
        setOrderDates(orderId, "2026-09-08 09:56:00", "2026-09-10 21:30:00");

        JsonPath serviceOrder =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/service-orders/{id}", orderId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertThat(serviceOrder.getString("entryDate")).isEqualTo(ENTRY_LOCAL);
        assertThat(serviceOrder.getString("departureDate")).isEqualTo(DEPARTURE_LOCAL);
        assertThat(serviceOrder.getString("closedAt")).isEqualTo(DEPARTURE_LOCAL);

        JsonPath list =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customers/{customerId}/devices", customerId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertOrderDates(list, "[0].lastOrder");

        JsonPath detail =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customer-devices/{id}", deviceId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertOrderDates(detail, "orders[0]");

        JsonPath updated =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(Map.of("label", "Furadeira reserva"))
                        .when()
                        .patch("/v1/customer-devices/{id}", deviceId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        assertOrderDates(updated, "orders[0]");
    }

    @Test
    @DisplayName("Merge keeps order dates of both devices in workshop local time")
    void shouldKeepWorkshopLocalOrderDatesAfterMerge() {
        int targetOrder = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int targetDevice = customerDeviceOf(targetOrder);
        setOrderDates(targetOrder, "2026-09-08 09:56:00", "2026-09-10 21:30:00");
        int sourceOrder = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int sourceDevice = customerDeviceOf(sourceOrder);
        setOrderDates(sourceOrder, "2026-01-01 08:00:00", "2026-01-10 18:00:00");

        JsonPath merged =
                given().spec(getAuthenticatedSpec())
                        .contentType(ContentType.JSON)
                        .body(Map.of("sourceIds", List.of(sourceDevice)))
                        .when()
                        .post("/v1/customer-devices/{id}/merge", targetDevice)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertOrderDates(merged, orderPath(targetOrder));
        assertThat(merged.getString(orderPath(sourceOrder) + ".entryDate"))
                .isEqualTo("2026-01-01T08:00:00");
        assertThat(merged.getString(orderPath(sourceOrder) + ".departureDate"))
                .isEqualTo("2026-01-10T18:00:00");
    }

    @Test
    @DisplayName("Duplicate candidates expose order dates in workshop local time")
    void shouldReturnWorkshopLocalOrderDatesOnDuplicateCandidates() {
        int order1 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int order2 = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int device1 = customerDeviceOf(order1);
        int device2 = customerDeviceOf(order2);
        setOrderDates(order1, "2026-09-08 09:56:00", "2026-09-10 21:30:00");
        setOrderDates(order2, "2026-01-01 08:00:00", "2026-01-10 18:00:00");

        JsonPath candidates =
                given().spec(getAuthenticatedSpec())
                        .queryParam("page", 0)
                        .queryParam("size", 10)
                        .when()
                        .get("/v1/customer-devices/duplicate-candidates")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(candidates.getList("content[0].devices.id", Integer.class))
                .containsExactlyInAnyOrder(device1, device2);
        assertOrderDates(
                candidates, "content[0].devices.find { it.id == " + device1 + " }.lastOrder");
    }

    @Test
    @DisplayName("Warranty counts from the workshop-local departure day")
    void shouldCountWarrantyFromWorkshopDepartureDay() {
        int orderId = fixtures.device(customerId, brandModelTypeId, technicianId, "ENTREGUE");
        int deviceId = customerDeviceOf(orderId);
        setOrderDates(orderId, "2026-09-08 09:56:00", "2026-09-10 21:30:00");
        jdbcTemplate.update("UPDATE service_orders SET warranty_days = 30 WHERE id = ?", orderId);

        JsonPath detail =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customer-devices/{id}", deviceId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(detail.getString("orders[0].warrantyUntil")).isEqualTo("2026-10-10");
        assertThat(detail.getString("warrantyUntil")).isEqualTo("2026-10-10");
    }

    @Test
    @DisplayName("Open order keeps departureDate and closedAt null on device endpoints")
    void shouldReturnNullDepartureAndClosedAtForOpenOrder() {
        int orderId = fixtures.device(customerId, brandModelTypeId, technicianId, "NOVO");
        int deviceId = customerDeviceOf(orderId);

        JsonPath detail =
                given().spec(getAuthenticatedSpec())
                        .when()
                        .get("/v1/customer-devices/{id}", deviceId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(detail.getString("orders[0].entryDate")).isEqualTo("2023-04-10T08:41:00");
        assertThat(detail.getString("orders[0].departureDate")).isNull();
        assertThat(detail.getString("orders[0].closedAt")).isNull();
    }

    private static void assertOrderDates(JsonPath json, String orderPath) {
        assertThat(json.getString(orderPath + ".entryDate")).isEqualTo(ENTRY_LOCAL);
        assertThat(json.getString(orderPath + ".departureDate")).isEqualTo(DEPARTURE_LOCAL);
        assertThat(json.getString(orderPath + ".closedAt")).isEqualTo(DEPARTURE_LOCAL);
    }

    private static String orderPath(int orderId) {
        return "orders.find { it.id == " + orderId + " }";
    }

    private int customerDeviceOf(int orderId) {
        Integer id =
                jdbcTemplate.queryForObject(
                        "SELECT id_customer_device FROM service_orders WHERE id = ?",
                        Integer.class,
                        orderId);
        assertThat(id).isNotNull();
        return id;
    }

    private void setOrderDates(int orderId, String entry, String departure) {
        jdbcTemplate.update(
                "UPDATE service_orders SET entry_date = ?, departure_date = ?, closed_at = ? WHERE id = ?",
                Timestamp.valueOf(entry),
                Timestamp.valueOf(departure),
                Timestamp.valueOf(departure),
                orderId);
    }
}

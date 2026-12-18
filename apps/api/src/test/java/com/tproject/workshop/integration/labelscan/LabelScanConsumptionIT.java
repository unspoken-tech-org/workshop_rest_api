package com.tproject.workshop.integration.labelscan;

import static com.tproject.workshop.integration.labelscan.LabelScanSupport.device;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.scanId;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.response.ValidatableResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** WORKS-163: atomic consumption of {@code labelScanId} by service orders and device PATCH. */
class LabelScanConsumptionIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int customerId;
    private int bmt;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        fixtures.serviceApiKey();
        customerId = fixtures.customer("Cliente Consumo");
        bmt = fixtures.brandModelType("Brastemp", "BRM54", "Purificador de Água");
    }

    @Test
    void shouldConsumeScanWithSnapshot_whenOrderCreatesNewDevice() {
        String scanId = scanId(getAuthenticatedSpec(), customerId, "FULL");

        int deviceId =
                openOrder(newDeviceBody(scanId))
                        .statusCode(201)
                        .extract()
                        .path("customerDevice.id");

        Map<String, Object> row =
                jdbcTemplate.queryForMap(
                        """
                        SELECT consumed_at, id_customer_device, saved_snapshot::text AS snapshot
                        FROM label_scans WHERE id = ?::uuid
                        """,
                        scanId);
        assertThat(row.get("consumed_at")).isNotNull();
        assertThat(row.get("id_customer_device")).isEqualTo(deviceId);
        assertThat(row.get("snapshot").toString())
                .contains("\"serialNumber\": \"SN-TESTE-0001\"")
                .contains("\"voltage\": \"V127\"")
                .contains("\"brand\": \"brastemp\"");

        openOrder(newDeviceBody(scanId))
                .statusCode(409)
                .body("code", equalTo("label-scan.already-used"));
    }

    @Test
    void shouldConsumeOnlyOnce_whenTwoOrdersRaceForTheSameScan() throws Exception {
        String scanId = scanId(getAuthenticatedSpec(), customerId, "FULL");
        getAuthenticatedSpec();
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Integer>> calls =
                List.of(1, 2).stream()
                        .map(i ->
                                CompletableFuture.supplyAsync(() -> {
                                    try {
                                        start.await();
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                    }
                                    return openOrder(newDeviceBody(scanId)).extract().statusCode();
                                }))
                        .toList();
        start.countDown();

        List<Integer> statuses = calls.stream().map(CompletableFuture::join).sorted().toList();

        assertThat(statuses).containsExactly(201, 409);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM customer_devices WHERE id_customer = ?",
                                Long.class,
                                customerId))
                .isEqualTo(1L);
    }

    @Test
    void shouldRejectWithoutConsuming_whenScanIsInvalidForTheSave() {
        int other = fixtures.customer("Outro", "52998224725", "masculino", "outro@example.com");
        String otherScan = scanId(getAuthenticatedSpec(), other, "FULL");
        String blurry = scanId(getAuthenticatedSpec(), customerId, "BLURRY");
        String empty = scanId(getAuthenticatedSpec(), customerId, "EMPTY");

        openOrder(newDeviceBody(otherScan)).statusCode(400).body("code", equalTo("erro.validacao"));
        openOrder(newDeviceBody(blurry)).statusCode(400).body("code", equalTo("erro.validacao"));
        openOrder(newDeviceBody(empty)).statusCode(400).body("code", equalTo("erro.validacao"));
        openOrder(newDeviceBody("nope")).statusCode(400).body("code", equalTo("erro.validacao"));
        openOrder(newDeviceBody(UUID.randomUUID().toString()))
                .statusCode(404)
                .body("code", equalTo("entity.not.found.for.request"));

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM label_scans WHERE consumed_at IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM customer_devices", Long.class))
                .isZero();
    }

    @Test
    void shouldConsume_whenOrderReusesTheSerialMatchedDevice() {
        int deviceId = device(jdbcTemplate, customerId, bmt, "SN-TESTE-0001", null);
        int unrelated = device(jdbcTemplate, customerId, bmt, "OUTRA", null);
        String scanId = scanId(getAuthenticatedSpec(), customerId, "FULL");

        openOrder(reentryBody(unrelated, scanId))
                .statusCode(400)
                .body("code", equalTo("erro.validacao"));
        openOrder(reentryBody(deviceId, scanId)).statusCode(201);

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT id_customer_device FROM label_scans WHERE id = ?::uuid",
                                Integer.class,
                                scanId))
                .isEqualTo(deviceId);
    }

    @Test
    void shouldConsumeOnPatch_whenDeviceIsAModelWithoutSerialCandidate() {
        int deviceId = device(jdbcTemplate, customerId, bmt, null, null);
        String scanId = scanId(getAuthenticatedSpec(), customerId, "FULL");
        Map<String, Object> body = new HashMap<>();
        body.put("serialNumber", "SN-TESTE-0001");
        body.put("voltage", "V127");
        body.put("labelScanId", scanId);

        patch(deviceId, body).statusCode(200).body("serialNumber", equalTo("SN-TESTE-0001"));
        patch(deviceId, body).statusCode(409).body("code", equalTo("label-scan.already-used"));

        Map<String, Object> row =
                jdbcTemplate.queryForMap(
                        "SELECT id_customer_device, saved_snapshot::text AS s FROM label_scans WHERE id = ?::uuid",
                        scanId);
        assertThat(row.get("id_customer_device")).isEqualTo(deviceId);
        assertThat(row.get("s").toString()).contains("\"voltage\": \"V127\"");
    }

    @Test
    void shouldRejectPatch_whenScanDidNotMatchTheDeviceAsModelWithoutSerial() {
        int deviceId = device(jdbcTemplate, customerId, bmt, "SN-TESTE-0001", null);
        String serialScan = scanId(getAuthenticatedSpec(), customerId, "FULL");

        patch(deviceId, Map.of("labelScanId", serialScan))
                .statusCode(400)
                .body("code", equalTo("erro.validacao"));
    }

    private ValidatableResponse openOrder(Map<String, Object> body) {
        return given().spec(getAuthenticatedSpec()).body(body).post("/v1/service-orders").then();
    }

    private ValidatableResponse patch(int deviceId, Map<String, Object> body) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .patch("/v1/customer-devices/" + deviceId)
                .then();
    }

    private Map<String, Object> newDeviceBody(String scanId) {
        Map<String, Object> device = new HashMap<>();
        device.put("customerId", customerId);
        device.put(
                "typeBrandModel",
                Map.of("type", "Purificador de Água", "brand", "Brastemp", "model", "BRM54"));
        device.put("colors", List.of("branco"));
        device.put("serialNumber", "SN-TESTE-0001");
        device.put("voltage", "V127");
        Map<String, Object> body = new HashMap<>();
        body.put("newDevice", device);
        body.put("problem", "Não liga");
        body.put("labelScanId", scanId);
        return body;
    }

    private Map<String, Object> reentryBody(int deviceId, String scanId) {
        Map<String, Object> body = new HashMap<>();
        body.put("customerDeviceId", deviceId);
        body.put("problem", "Voltou");
        body.put("labelScanId", scanId);
        return body;
    }
}

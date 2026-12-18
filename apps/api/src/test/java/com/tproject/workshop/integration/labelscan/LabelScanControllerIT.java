package com.tproject.workshop.integration.labelscan;

import static com.tproject.workshop.integration.labelscan.LabelScanSupport.device;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.jpeg;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.png;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.scan;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.webp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** WORKS-163: {@code POST /v1/label-scans} against the real schema with the fake extractor. */
class LabelScanControllerIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int customerId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        fixtures.serviceApiKey();
        customerId = fixtures.customer("Cliente Leitura");
    }

    @Test
    void shouldReturn201WithExactCatalogMatchAndPersistScan_whenLabelIsReadable() {
        int brandId = fixtures.brand("Brastemp");
        int modelId = fixtures.model("brm-54");
        int typeId = fixtures.type("purificador de agua");

        JsonPath body =
                scan(getAuthenticatedSpec(), customerId, webp("FULL"))
                        .statusCode(201)
                        .header("Location", nullValue())
                        .extract()
                        .jsonPath();

        assertThat(body.getString("qualityIssue")).isNull();
        assertThat(body.getBoolean("sampleOptInAvailable")).isFalse();
        assertThat(body.getString("extracted.brand.value")).isEqualTo("Brastemp");
        assertThat(body.getString("extracted.voltage.value")).isEqualTo("V127");
        assertThat(body.getInt("suggestion.brand.brandId")).isEqualTo(brandId);
        assertThat(body.getInt("suggestion.model.modelId")).isEqualTo(modelId);
        assertThat(body.getInt("suggestion.type.typeId")).isEqualTo(typeId);
        assertThat(body.getString("suggestion.serialNumber")).isEqualTo("SN-TESTE-0001");
        assertThat(body.getString("suggestion.voltage")).isEqualTo("V127");
        assertThat(body.getString("existingDevice.match")).isEqualTo("NONE");
        assertThat(body.getList("existingDevice.candidates")).isEmpty();
        assertThat(body.getBoolean("serialOnOtherCustomer")).isFalse();

        Map<String, Object> row =
                jdbcTemplate.queryForMap(
                        "SELECT id_customer, llm_model, consumed_at FROM label_scans WHERE id = ?::uuid",
                        body.getString("scanId"));
        assertThat(row.get("id_customer")).isEqualTo(customerId);
        assertThat(row.get("llm_model")).isEqualTo("fake-label-extractor");
        assertThat(row.get("consumed_at")).isNull();
    }

    @Test
    void shouldPreferBrandModelHistoryAndFlagSerialOnOtherCustomer_withoutExposingIt() {
        int brandId = fixtures.brand("Brastemp");
        int modelId = fixtures.model("BRM54");
        fixtures.type("Purificador de Água");
        int fridge = fixtures.type("Geladeira");
        int other =
                fixtures.customer("Outro Cliente", "52998224725", "masculino", "outro@example.com");
        device(
                jdbcTemplate,
                other,
                fixtures.brandModelType(brandId, modelId, fridge),
                "  sn-teste-0001 ",
                null);

        JsonPath body =
                scan(getAuthenticatedSpec(), customerId, webp("FULL"))
                        .statusCode(201)
                        .extract()
                        .jsonPath();

        assertThat(body.getInt("suggestion.type.typeId")).isEqualTo(fridge);
        assertThat(body.getBoolean("serialOnOtherCustomer")).isTrue();
        assertThat(body.getString("existingDevice.match")).isEqualTo("NONE");
        assertThat(body.getList("existingDevice.candidates")).isEmpty();
    }

    @Test
    void shouldMatchTypeByTokens_whenNoExactTypeExists() {
        int purifier = fixtures.type("Purificador");
        fixtures.type("Água Gelada Purificador Industrial");

        JsonPath body =
                scan(getAuthenticatedSpec(), customerId, jpeg("FULL"))
                        .statusCode(201)
                        .extract()
                        .jsonPath();

        assertThat(body.getInt("suggestion.type.typeId")).isEqualTo(purifier);
        assertThat(body.getString("suggestion.brand.value")).isNull();
        assertThat(body.getString("suggestion.brand.brandId")).isNull();
    }

    @Test
    void shouldReturnSerialMatch_whenCustomerHasDeviceWithSameNormalizedSerial() {
        int bmt = fixtures.brandModelType("Brastemp", "BRM54", "Purificador de Água");
        int deviceId = device(jdbcTemplate, customerId, bmt, " SN-teste-0001", "V220");

        JsonPath body =
                scan(getServiceAuthenticatedSpec(), customerId, webp("FULL"))
                        .statusCode(201)
                        .extract()
                        .jsonPath();

        assertThat(body.getString("existingDevice.match")).isEqualTo("SERIAL");
        assertThat(body.getInt("existingDevice.candidates[0].id")).isEqualTo(deviceId);
        assertThat(body.getString("existingDevice.candidates[0].code")).isEqualTo("AP-" + deviceId);
        assertThat(body.getString("existingDevice.candidates[0].voltage")).isEqualTo("V220");
        assertThat(body.getBoolean("serialOnOtherCustomer")).isFalse();
    }

    @Test
    void shouldReturnModelWithoutSerialCandidatesWithVoltage_whenSameModelHasNoSerial() {
        int bmt = fixtures.brandModelType("Brastemp", "BRM54", "Purificador de Água");
        int withoutSerial = device(jdbcTemplate, customerId, bmt, null, null);
        device(jdbcTemplate, customerId, bmt, "OUTRA-SERIE", "V127");

        JsonPath body =
                scan(getAuthenticatedSpec(), customerId, webp("FULL"))
                        .statusCode(201)
                        .extract()
                        .jsonPath();

        assertThat(body.getString("existingDevice.match")).isEqualTo("MODEL_WITHOUT_SERIAL");
        assertThat(body.getList("existingDevice.candidates.id")).containsExactly(withoutSerial);
        assertThat(body.getMap("existingDevice.candidates[0]")).containsKey("voltage");
        assertThat(body.getString("existingDevice.candidates[0].voltage")).isNull();
    }

    @Test
    void shouldSkipMatching_whenQualityIssueIsReported() {
        int bmt = fixtures.brandModelType("Brastemp", "BRM54", "Purificador de Água");
        device(jdbcTemplate, customerId, bmt, null, null);

        scan(getAuthenticatedSpec(), customerId, webp("BLURRY"))
                .statusCode(201)
                .body("qualityIssue", equalTo("BLURRY"))
                .body("suggestion.type.value", nullValue())
                .body("suggestion.brand.brandId", nullValue())
                .body("existingDevice.match", equalTo("NONE"))
                .body("serialOnOtherCustomer", equalTo(false))
                .body("sampleOptInAvailable", equalTo(false));
    }

    @Test
    void shouldReturn400_whenCustomerIdOrImageIsMissingOrInvalid() {
        scan(getAuthenticatedSpec(), null, webp("FULL"))
                .statusCode(400)
                .body("code", equalTo("erro.validacao"));
        scan(getAuthenticatedSpec(), "abc", webp("FULL"))
                .statusCode(400)
                .body("code", equalTo("erro.validacao"));
        scan(getAuthenticatedSpec(), customerId, null)
                .statusCode(400)
                .body("code", equalTo("erro.validacao"));
    }

    @Test
    void shouldReturn404_whenCustomerDoesNotExist() {
        scan(getAuthenticatedSpec(), 999_999, webp("FULL"))
                .statusCode(404)
                .body("code", equalTo("entity.not.found.for.request"));
    }

    @Test
    void shouldReturn415_whenMagicBytesAreNotWebpOrJpeg() {
        scan(getAuthenticatedSpec(), customerId, png())
                .statusCode(415)
                .body("code", equalTo("label-scan.unsupported-media"));
    }

    @Test
    void shouldReturn413_whenImageExceeds900KiB() {
        byte[] big = new byte[921_601];
        System.arraycopy(webp("FULL"), 0, big, 0, 12);

        scan(getAuthenticatedSpec(), customerId, big)
                .statusCode(413)
                .body("code", equalTo("payload.too.large"));
    }

    @Test
    void shouldReturn503WithoutPersisting_whenExtractionIsUnavailable() {
        scan(getAuthenticatedSpec(), customerId, webp("UNAVAILABLE"))
                .statusCode(503)
                .body("code", equalTo("label-extraction.unavailable"));

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM label_scans", Long.class))
                .isZero();
    }

    @Test
    void shouldReturn429WithRetryAfter_whenDailyLimitIsReached() {
        jdbcTemplate.update(
                """
                INSERT INTO label_scans (id_customer, extracted, suggestion, llm_model, latency_ms)
                SELECT ?, '{}'::jsonb, '{}'::jsonb, 'm', 0 FROM generate_series(1, 100)
                """,
                customerId);

        String retryAfter =
                scan(getAuthenticatedSpec(), customerId, webp("FULL"))
                        .statusCode(429)
                        .body("code", equalTo("label-scan.daily-limit-reached"))
                        .extract()
                        .header("Retry-After");

        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 86_400L);
    }

    @Test
    void shouldReturn401_whenNotAuthenticated() {
        scan(SPEC, customerId, webp("FULL")).statusCode(401);
    }
}

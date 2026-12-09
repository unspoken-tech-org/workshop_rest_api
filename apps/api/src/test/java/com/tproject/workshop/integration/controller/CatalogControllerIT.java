package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.service.auth.JwtService;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

class CatalogControllerIT extends AbstractIntegrationTest {

    private static final String PATH = "/v1/catalogs/similar";

    @Autowired private ApplicationContext context;
    @Autowired private JwtService jwtService;

    private IntegrationFixtures fixtures;
    private long adminKeyId;
    private int customerId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        adminKeyId = fixtures.adminApiKey();
        customerId = fixtures.customer("Cliente");
    }

    @Test
    void shouldReturnSimilarBrandWithDeviceCount_whenNameHasTypos() {
        int brandId = fixtures.brand("Electrolux");
        devices(link(brandId, "df44", "geladeira"), 2);
        devices(link(brandId, "lt12", "lavadora"), 1);
        fixtures.brand("Brastemp");

        JsonPath body = similar("BRAND", "eletroluxx", null);

        assertNoExisting(body);
        assertThat(body.getList("similar")).containsExactly(item(brandId, "electrolux", 3));
    }

    @Test
    void shouldCountDevicesAndNotServiceOrders_whenDeviceHasSeveralOrders() {
        int brandId = fixtures.brand("Electrolux");
        int technicianId = fixtures.technician("Tecnico", "1");
        fixtures.device(customerId, link(brandId, "df44", "geladeira"), technicianId, "ENTREGUE");
        jdbcTemplate.update(
                """
                INSERT INTO service_orders (id_customer_device, device_status, id_technician,
                    entry_date, problem, has_urgency, is_revision)
                SELECT id_customer_device, device_status, id_technician, entry_date, problem,
                    has_urgency, is_revision
                FROM service_orders
                """);

        assertThat(similar("BRAND", "electrolux", null).getInt("existing.deviceCount"))
                .isEqualTo(1);
    }

    @Test
    void shouldReturnOnlyExisting_whenKeyIsTheSame() {
        int brandId = fixtures.brand("black decker");
        fixtures.brand("black deckers");

        JsonPath body = similar("BRAND", "Black&Decker", null);

        assertThat(body.getMap("existing")).isEqualTo(item(brandId, "black decker", 0));
        assertThat(body.getList("similar")).isEmpty();
    }

    @Test
    void shouldFindExistingAndSimilarType_whenKindIsType() {
        int typeId = fixtures.type("Forno Elétrico");
        devices(link(fixtures.brand("Fischer"), "gourmet", "Forno Elétrico"), 2);
        // same name in another catalog must not leak into the answer
        fixtures.brand("eletrico forno");

        JsonPath reordered = similar("TYPE", "eletrico forno", null);
        JsonPath existing = similar("TYPE", "FORNO-ELETRICO", null);

        assertNoExisting(reordered);
        assertThat(reordered.getList("similar")).containsExactly(item(typeId, "forno elétrico", 2));
        assertThat(existing.getMap("existing")).isEqualTo(item(typeId, "forno elétrico", 2));
    }

    @Test
    void shouldReturnOnlyModelsOfTheBrand_whenKindIsModel() {
        int brandId = fixtures.brand("Arno");
        int otherBrandId = fixtures.brand("Mondial");
        int modelId = fixtures.model("mega turbo 30");
        devices(link(brandId, "mega turbo 30", "ventilador"), 1);
        devices(link(brandId, "mega turbo 30", "circulador"), 1);
        devices(link(otherBrandId, "mega turbo 30", "ventilador"), 3);
        link(otherBrandId, "mega turbos 30", "ventilador");
        fixtures.model("mega turbu 30");

        JsonPath body = similar("MODEL", "mega trubo 30", brandId);

        assertNoExisting(body);
        assertThat(body.getList("similar")).containsExactly(item(modelId, "mega turbo 30", 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"mega turbo 40", "40 mega turbo", "mega turbo 3"})
    void shouldNotReturnModel_whenDigitsDiffer(String name) {
        int brandId = fixtures.brand("Arno");
        link(brandId, "mega turbo 30", "ventilador");

        JsonPath body = similar("MODEL", name, brandId);

        assertNoExisting(body);
        assertThat(body.getList("similar")).isEmpty();
    }

    @Test
    void shouldReturnExistingModelWithBrandCount_whenModelBelongsToAnotherBrand() {
        int brandId = fixtures.brand("Arno");
        int otherBrandId = fixtures.brand("Mondial");
        int modelId = fixtures.model("mega turbo 30");
        devices(link(otherBrandId, "mega turbo 30", "ventilador"), 3);
        link(brandId, "mega turbos 30", "ventilador");

        JsonPath own = similar("MODEL", "Mega-Turbo 30", brandId);
        JsonPath other = similar("MODEL", "Mega-Turbo 30", otherBrandId);

        assertThat(own.getMap("existing")).isEqualTo(item(modelId, "mega turbo 30", 0));
        assertThat(own.getList("similar")).isEmpty();
        assertThat(other.getMap("existing")).isEqualTo(item(modelId, "mega turbo 30", 3));
    }

    @Test
    void shouldReturnThreeMostSimilar_whenThereAreMoreCandidates() {
        // The farthest name has the lowest id and the most devices, and must still be left out.
        int twoEdits = fixtures.brand("samsungxy");
        devices(link(twoEdits, "m1", "tv"), 5);
        int tieLowerId = fixtures.brand("samsungb");
        int tieHigherId = fixtures.brand("samsungc");
        int mostDevices = fixtures.brand("samsungd");
        devices(link(tieLowerId, "m1", "tv"), 1);
        devices(link(tieHigherId, "m1", "tv"), 1);
        devices(link(mostDevices, "m1", "tv"), 2);

        JsonPath body = similar("BRAND", "samsung", null);

        assertThat(body.getList("similar.id", Integer.class))
                .containsExactly(mostDevices, tieLowerId, tieHigherId);
    }

    @Test
    void shouldPutReorderedWordsFirst_whenOthersHaveMoreDevices() {
        int edited = fixtures.type("seca lavas");
        int reordered = fixtures.type("lava seca");
        devices(link(fixtures.brand("LG"), "m1", "seca lavas"), 4);

        assertThat(similar("TYPE", "seca lava", null).getList("similar.id", Integer.class))
                .containsExactly(reordered, edited);
    }

    @ParameterizedTest
    @CsvSource({"TYPE,", "BRAND,", "MODEL,1"})
    void shouldReturnNothing_whenNameKeyIsEmpty(String kind, Integer brandId) {
        JsonPath body = similar(kind, "---", brandId);

        assertNoExisting(body);
        assertThat(body.getList("similar")).isEmpty();
    }

    @Test
    void shouldAcceptNameWithMaximumLength() {
        assertThat(similar("BRAND", "a".repeat(200), null).getList("similar")).isEmpty();
    }

    static Stream<Map<String, Object>> invalidBodies() {
        return Stream.of(
                Map.of("name", "electrolux"),
                Map.of("kind", "COLOR", "name", "electrolux"),
                Map.of("kind", "", "name", "electrolux"),
                Map.of("kind", 1, "name", "electrolux"),
                Map.of("kind", "BRAND"),
                Map.of("kind", "BRAND", "name", "  "),
                Map.of("kind", "BRAND", "name", "a".repeat(201)),
                Map.of("kind", "MODEL", "name", "mega turbo"),
                Map.of("kind", "MODEL", "name", "mega turbo", "brandId", "abc"));
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void shouldReturn400_whenFieldIsInvalid(Map<String, Object> body) {
        JsonPath problem = post(getAuthenticatedSpec(), body, HttpStatus.BAD_REQUEST);

        assertThat(problem.getInt("status")).isEqualTo(400);
        assertThat(problem.getString("code")).isNotBlank();
        assertThat(problem.getString("detail")).isNotBlank();
    }

    @Test
    void shouldReturn401_whenThereIsNoToken() {
        post(SPEC, Map.of("kind", "BRAND", "name", "lg"), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldReturn403_whenRoleIsNotAllowed() {
        String token =
                jwtService.generateAccessToken(
                        "guest",
                        Map.of("apiKeyId", adminKeyId, "roles", List.of("ROLE_GUEST"), "tv", 0));

        given().spec(SPEC)
                .header("Authorization", "Bearer " + token)
                .body(Map.of("kind", "BRAND", "name", "lg"))
                .post(PATH)
                .then()
                .statusCode(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void shouldAllowServiceRole() {
        fixtures.serviceApiKey();

        post(
                getServiceAuthenticatedSpec(),
                Map.of("kind", "BRAND", "name", "electrolux"),
                HttpStatus.OK);
    }

    @Test
    void shouldNotWriteToTheDatabase() {
        int brandId = fixtures.brand("Arno");
        devices(link(brandId, "mega turbo 30", "ventilador"), 1);
        List<String> before = catalogRows();

        similar("TYPE", "ventiladores", null);
        similar("BRAND", "marca nova", null);
        similar("MODEL", "modelo novo", brandId);
        similar("MODEL", "mega turbo 30", brandId);

        assertThat(catalogRows()).isEqualTo(before);
    }

    private int link(int brandId, String model, String type) {
        return fixtures.brandModelType(brandId, fixtures.model(model), fixtures.type(type));
    }

    private void devices(int brandModelTypeId, int count) {
        for (int i = 0; i < count; i++) {
            jdbcTemplate.update(
                    "INSERT INTO customer_devices (id_customer, id_brand_model_type, color_ids)"
                            + " VALUES (?, ?, '{}'::int[])",
                    customerId,
                    brandModelTypeId);
        }
    }

    /** Full content of the catalog tables, including timestamps. */
    private List<String> catalogRows() {
        return jdbcTemplate.queryForList(
                """
                SELECT 'type' || t::text FROM types t
                UNION ALL SELECT 'brand' || b::text FROM brands b
                UNION ALL SELECT 'model' || m::text FROM models m
                UNION ALL SELECT 'link' || l::text FROM brands_models_types l
                UNION ALL SELECT 'device' || d::text FROM customer_devices d
                ORDER BY 1
                """,
                String.class);
    }

    private static Map<String, Object> item(int id, String name, int deviceCount) {
        return Map.of("id", id, "name", name, "deviceCount", deviceCount);
    }

    private static void assertNoExisting(JsonPath body) {
        assertThat(body.getMap("$")).containsEntry("existing", null);
    }

    private JsonPath similar(String kind, String name, Integer brandId) {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", kind);
        body.put("name", name);
        body.put("brandId", brandId);
        return post(getAuthenticatedSpec(), body, HttpStatus.OK);
    }

    private JsonPath post(
            RequestSpecification spec, Map<String, Object> body, HttpStatus expected) {
        return given().spec(spec)
                .body(body)
                .post(PATH)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }
}

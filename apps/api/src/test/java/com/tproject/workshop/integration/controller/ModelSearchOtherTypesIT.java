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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/** {@code includeOtherTypes} of {@code POST /v1/model/search}. */
class ModelSearchOtherTypesIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int brandId;
    private int otherBrandId;
    private int selectedTypeId;
    private int verticalId;
    private int roboId;

    @BeforeEach
    void seedCatalog() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        brandId = fixtures.brand("Electrolux");
        otherBrandId = fixtures.brand("Philco");
        selectedTypeId = fixtures.type("Lavadora");
        verticalId = fixtures.type("Aspirador Vertical");
        roboId = fixtures.type("Aspirador Robo");
    }

    @ParameterizedTest(name = "includeOtherTypes = {0}")
    @NullSource
    @ValueSource(strings = "false")
    @DisplayName("Keeps the models, order and total of the selected type by default")
    void shouldKeepTheSelectedTypeOnly_whenOtherTypesAreNotIncluded(Boolean includeOtherTypes) {
        link(brandId, selectedTypeId, "stk13 plus");
        link(brandId, selectedTypeId, "st-k13");
        link(brandId, selectedTypeId, "stk13a");
        link(brandId, selectedTypeId, "novo stk13");
        link(brandId, verticalId, "stk13a");
        link(brandId, verticalId, "stk13b");

        JsonPath all = search(null, includeOtherTypes, 0, 15);
        JsonPath filtered = search("stk13", includeOtherTypes, 0, 15);

        assertThat(models(all)).containsExactly("st-k13", "stk13a", "novo stk13", "stk13 plus");
        assertThat(all.getInt("totalElements")).isEqualTo(4);
        assertThat(models(filtered)).containsExactly("stk13 plus", "stk13a", "novo stk13");
        assertThat(filtered.getInt("totalElements")).isEqualTo(3);
        assertThat(all.getList("content.inSelectedType")).containsOnly(true);
        assertThat(all.getList("content.typeNames")).containsOnly(List.of());
    }

    @Test
    @DisplayName("Does not rank by key when other types are not included")
    void shouldKeepPrefixMatchesFirst_whenOtherTypesAreNotIncluded() {
        link(brandId, selectedTypeId, "turbo max 10");
        link(brandId, selectedTypeId, "turbo-max");

        assertThat(models(search("turbo max", false, 0, 15)))
                .containsExactly("turbo max 10", "turbo-max");
    }

    @Test
    @DisplayName("Treats a missing field as false")
    void shouldKeepTheSelectedTypeOnly_whenTheFieldIsMissing() {
        link(brandId, selectedTypeId, "stk13a");
        link(brandId, verticalId, "stk13b");

        JsonPath body = post(Map.of("typeId", selectedTypeId, "brandId", brandId));

        assertThat(models(body)).containsExactly("stk13a");
        assertThat(body.getInt("totalElements")).isEqualTo(1);
    }

    @Test
    @DisplayName("Lists the types of a model of another type by number of devices, then name")
    void shouldReturnTypeNamesByUsage_whenTheModelIsOnlyInOtherTypes() {
        int bivoltId = fixtures.type("Aspirador Bivolt");
        int robo = link(brandId, roboId, "stk13");
        int vertical = link(brandId, verticalId, "stk13");
        link(brandId, bivoltId, "stk13");
        link(brandId, fixtures.type("Aspirador Agua"), "stk13");
        // Used a lot, but under another brand: neither its type nor its devices count.
        int otherBrand = link(otherBrandId, fixtures.type("Ventilador"), "stk13");
        int otherBrandRobo = link(otherBrandId, roboId, "stk13");
        int customerId = fixtures.customer("Cliente");
        devices(customerId, robo, 1);
        devices(customerId, vertical, 2);
        devices(customerId, otherBrand, 3);
        devices(customerId, otherBrandRobo, 3);

        JsonPath body = search("stk13", true, 0, 15);

        assertThat(models(body)).containsExactly("stk13");
        assertThat(body.getInt("totalElements")).isEqualTo(1);
        assertThat(body.getBoolean("content[0].inSelectedType")).isFalse();
        assertThat(body.getList("content[0].typeNames", String.class))
                .containsExactly(
                        "aspirador vertical",
                        "aspirador robo",
                        "aspirador agua",
                        "aspirador bivolt");
    }

    @Test
    @DisplayName("Returns once, without type names, a model of the selected type and of others")
    void shouldReturnTheModelOnce_whenItIsInTheSelectedTypeAndInOthers() {
        link(brandId, selectedTypeId, "stk13");
        link(brandId, verticalId, "stk13");
        link(brandId, roboId, "stk13");

        JsonPath body = search("stk13", true, 0, 15);

        assertThat(models(body)).containsExactly("stk13");
        assertThat(body.getInt("totalElements")).isEqualTo(1);
        assertThat(body.getBoolean("content[0].inSelectedType")).isTrue();
        assertThat(body.getList("content[0].typeNames")).isEmpty();
    }

    @Test
    @DisplayName(
            "Without typeId returns all models of the brand across types ignoring includeOtherTypes")
    void shouldReturnAllTypesWithTypeNames_whenTypeIdIsOmitted() {
        link(brandId, selectedTypeId, "alpha washer");
        link(brandId, verticalId, "alpha vertical");
        link(brandId, selectedTypeId, "dual model");
        link(brandId, verticalId, "dual model");
        link(brandId, roboId, "dual model");
        link(otherBrandId, selectedTypeId, "other brand model");

        JsonPath withoutInclude =
                post(Map.of("brandId", brandId, "includeOtherTypes", false, "page", 0, "size", 15));
        JsonPath withInclude =
                post(Map.of("brandId", brandId, "includeOtherTypes", true, "page", 0, "size", 15));

        assertThat(models(withoutInclude))
                .containsExactly("dual model", "alpha washer", "alpha vertical");
        assertThat(withoutInclude.getInt("totalElements")).isEqualTo(3);
        assertThat(withoutInclude.getList("content.inSelectedType")).containsOnly(false);
        assertThat(withoutInclude.getList("content[0].typeNames", String.class))
                .containsExactly("aspirador robo", "aspirador vertical", "lavadora");
        assertThat(withoutInclude.getList("content[1].typeNames", String.class))
                .containsExactly("lavadora");
        assertThat(withoutInclude.getList("content[2].typeNames", String.class))
                .containsExactly("aspirador vertical");

        assertThat(models(withInclude)).containsExactlyElementsOf(models(withoutInclude));
        assertThat(withInclude.getInt("totalElements")).isEqualTo(3);
        assertThat(withInclude.getList("content.inSelectedType")).containsOnly(false);
    }

    @Test
    @DisplayName("Never returns models of another brand")
    void shouldIgnoreOtherBrands_whenOtherTypesAreIncluded() {
        link(brandId, verticalId, "stk13");
        link(otherBrandId, verticalId, "stk13a");
        link(otherBrandId, selectedTypeId, "stk13b");

        assertThat(models(search("stk13", true, 0, 15))).containsExactly("stk13");
        JsonPath all = search(null, true, 0, 15);
        assertThat(models(all)).containsExactly("stk13");
        assertThat(all.getInt("totalElements")).isEqualTo(1);
    }

    @Test
    @DisplayName("Orders by same key, prefix and rest, with the selected type first in each group")
    void shouldOrderByMatchGroupThenSelectedType_whenQueryIsGiven() {
        link(brandId, selectedTypeId, "novo modelo stk13");
        link(brandId, verticalId, "o stk13");
        link(brandId, selectedTypeId, "stk13 modelo longo");
        link(brandId, verticalId, "stk13 a");
        link(brandId, verticalId, "stk13");

        assertThat(models(search("stk13", true, 0, 15)))
                .containsExactly(
                        "stk13", "stk13 modelo longo", "stk13 a", "novo modelo stk13", "o stk13");
    }

    @Test
    @DisplayName("Ranks a model with the same key first even when it is spelled differently")
    void shouldRankTheSameKeyFirst_whenTheSpellingDiffers() {
        link(brandId, selectedTypeId, "turbo max 10");
        link(brandId, verticalId, "turbo-max");

        assertThat(models(search("Túrbo Max", true, 0, 15)))
                .containsExactly("turbo-max", "turbo max 10");
    }

    @Test
    @DisplayName("Does not treat two empty keys as the same name")
    void shouldNotMatchByKey_whenTheQueryKeyIsEmpty() {
        // Only [a-z0-9] goes into name_key, so a Cyrillic name has an empty one.
        link(brandId, selectedTypeId, "новый пылесос");
        link(brandId, verticalId, "пылесос 10");

        assertThat(models(search("пылесос", true, 0, 15)))
                .containsExactly("пылесос 10", "новый пылесос");
    }

    @Test
    @DisplayName("Lists the selected type first when there is no query")
    void shouldListTheSelectedTypeFirst_whenThereIsNoQuery() {
        link(brandId, verticalId, "a1");
        link(brandId, verticalId, "b1");
        link(brandId, selectedTypeId, "modelo longo");
        link(brandId, selectedTypeId, "z100");

        assertThat(models(search(null, true, 0, 15)))
                .containsExactly("z100", "modelo longo", "a1", "b1");
    }

    @ParameterizedTest(name = "query {0}")
    @NullSource
    @ValueSource(strings = "stk")
    @DisplayName("Pages neither repeat nor skip models")
    void shouldPaginateEveryModelOnce_whenOtherTypesAreIncluded(String query) {
        for (int i = 0; i < 7; i++) {
            link(brandId, verticalId, "stk1" + i);
            link(brandId, i % 2 == 0 ? selectedTypeId : roboId, "stk1" + i);
        }

        List<String> paged = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            JsonPath body = search(query, true, page, 2);
            assertThat(body.getInt("totalElements")).isEqualTo(7);
            assertThat(body.getInt("totalPages")).isEqualTo(4);
            paged.addAll(models(body));
        }

        assertThat(paged)
                .containsExactly("stk10", "stk12", "stk14", "stk16", "stk11", "stk13", "stk15");
    }

    @ParameterizedTest(name = "\"{0}\" is matched literally")
    @ValueSource(strings = {"stk%", "stk_", "stk\\"})
    @DisplayName("LIKE metacharacters are literal in the prefix group")
    void shouldMatchLiterally_whenTheQueryHasLikeMetacharacters(String query) {
        link(brandId, selectedTypeId, "stk 900");
        link(brandId, verticalId, query + " 950");

        assertThat(models(search(query, true, 0, 15))).containsExactly(query + " 950", "stk 900");
    }

    private int link(int brand, int type, String model) {
        return fixtures.brandModelType(brand, fixtures.model(model), type);
    }

    private void devices(int customerId, int brandModelTypeId, int amount) {
        for (int i = 0; i < amount; i++) {
            jdbcTemplate.update(
                    "INSERT INTO customer_devices (id_customer, id_brand_model_type, color_ids)"
                            + " VALUES (?, ?, '{}'::int[])",
                    customerId,
                    brandModelTypeId);
        }
    }

    private static List<String> models(JsonPath body) {
        return body.getList("content.model", String.class);
    }

    private JsonPath search(String query, Boolean includeOtherTypes, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        params.put("typeId", selectedTypeId);
        params.put("brandId", brandId);
        params.put("query", query);
        params.put("includeOtherTypes", includeOtherTypes);
        params.put("page", page);
        params.put("size", size);
        return post(params);
    }

    private JsonPath post(Map<String, Object> params) {
        return given().spec(getAuthenticatedSpec())
                .body(params)
                .post("/v1/model/search")
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }
}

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * User input reaching LIKE/ILIKE filters of the catalog and customer searches is matched literally:
 * {@code %} and {@code _} are not wildcards and {@code \} never breaks the pattern (no 500). The
 * device half of this guard moved to the service order routes and lives in {@link
 * ServiceOrderSearchIT}.
 */
class LikeMetacharacterSearchIT extends AbstractIntegrationTest {

    private static final String BARRA = "Barra \\ Invertida";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int brandId;
    private int typeId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        int modelId = fixtures.model("Turbo 1000");
        brandId = fixtures.brand("Britânia");
        typeId = fixtures.type("Ventilador");
        fixtures.brandModelType(brandId, modelId, typeId);
        int customer = fixtures.customer(BARRA, "98765432103", null, "barra@example.com");
        fixtures.customerPhone(customer, "44911110005", true, "Celular");
    }

    @ParameterizedTest(name = "phone \"{0}\" matches nothing")
    @ValueSource(strings = {"%", "_", "\\", "%%", "4491111000_"})
    @DisplayName("The customer phone filter does not treat input as a wildcard")
    void shouldNotTreatPhoneAsWildcard_whenThePhoneHasMetacharacters(String phone) {
        assertThat(post("/v1/customer/search", Map.of("phone", phone)).getList("content"))
                .isEmpty();
    }

    @ParameterizedTest(name = "phone \"{0}\" finds the customer")
    @ValueSource(strings = {"10005"})
    @DisplayName("The customer phone filter still matches partial digits")
    void shouldMatchPartialPhoneDigits_whenThePhoneIsNumeric(String phone) {
        assertThat(
                        post("/v1/customer/search", Map.of("phone", phone))
                                .getList("content.name", String.class))
                .containsExactly(BARRA);
    }

    @ParameterizedTest(name = "search with \"{0}\" answers 200")
    @ValueSource(strings = {"%", "_", "\\", "100%", "a_b", "ending\\", "%_\\"})
    @DisplayName("Customer and catalog searches accept LIKE metacharacters")
    void shouldAnswerOk_whenTheSearchesHaveLikeMetacharacters(String term) {
        post("/v1/customer/search", Map.of("searchName", term, "searchEmail", term));
        post("/v1/brand/search", Map.of("query", term));
        post("/v1/model/search", Map.of("query", term, "typeId", typeId, "brandId", brandId));
        post(
                "/v1/model/search",
                Map.of(
                        "query",
                        term,
                        "typeId",
                        typeId,
                        "brandId",
                        brandId,
                        "includeOtherTypes",
                        true));
        post("/v1/type/search", Map.of("query", term));
    }

    @Test
    @DisplayName("The brand search stays accent-insensitive")
    void shouldIgnoreAccents_whenSearchingTheBrand() {
        // BrandService stores the catalog name in lower case; the search has to unaccent it.
        assertThat(post("/v1/brand/search", Map.of("query", "britania")).getList("content.brand"))
                .containsExactly("britânia");
    }

    private JsonPath post(String path, Map<String, Object> body) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .when()
                .post(path)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }
}

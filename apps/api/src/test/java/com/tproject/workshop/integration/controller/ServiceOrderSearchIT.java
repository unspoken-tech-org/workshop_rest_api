package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * The {@code q} of {@code GET /v1/service-orders}: fuzzy free text over customer, type and brand
 * (decision 10), the customer document (CPF/CNPJ, formatted or not) and the literal handling of
 * LIKE metacharacters. Successor of the coverage that lived in the {@code /v1/device} facade ITs.
 */
class ServiceOrderSearchIT extends AbstractIntegrationTest {

    private static final String PATH = "/v1/service-orders";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;

    private int alfonsoOrder;
    private int joaoOrder;
    private int mariaOrder;
    private int numericCnpjOrder;
    private int alphanumericCnpjOrder;
    private int percentOrder;
    private int underscoreOrder;
    private int wildcardTwinOrder;
    private int backslashOrder;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        int technician = fixtures.technician("Busca Tecnico", "T030");
        int ventilator = fixtures.brandModelType("Britânia", "Turbo 1000", "Ventilador");
        int microwave = fixtures.brandModelType("Mondial", "Emb 30", "Micro-ondas");
        int cellphone = fixtures.brandModelType("Samsung", "Galaxy", "Celular");

        int alfonso =
                fixtures.customer(
                        "Alfonso Zimmer", "31781477051", "masculino", "alfonso@example.com");
        fixtures.customerPhone(alfonso, "4430356678", true, "Celular");
        int joao =
                fixtures.customer(
                        "João Pedro da Silva", "52998224725", "masculino", "joao@example.com");
        int maria =
                fixtures.customer(
                        "Maria Aparecida Souza", "11144477735", "feminino", "maria@example.com");
        int numericCnpj =
                fixtures.customer(
                        "Oficina Alfa", "11222333000181", null, "oficina.alfa@example.com");
        int alphanumericCnpj =
                fixtures.customer(
                        "Oficina Beta", "12ABC34501DE35", null, "oficina.beta@example.com");
        int percent =
                fixtures.customer(
                        "Loja 100% Eletrica", "98765432100", null, "loja.percent@example.com");
        int underscore =
                fixtures.customer(
                        "Oficina a_b", "98765432101", null, "oficina.underscore@example.com");
        int wildcardTwin =
                fixtures.customer("Oficina axb", "98765432102", null, "oficina.twin@example.com");
        int backslash =
                fixtures.customer("Barra \\ Invertida", "98765432103", null, "barra@example.com");

        alfonsoOrder = fixtures.device(alfonso, ventilator, technician, "NOVO");
        joaoOrder = fixtures.device(joao, microwave, technician, "NOVO");
        mariaOrder = fixtures.device(maria, cellphone, technician, "NOVO");
        numericCnpjOrder = fixtures.device(numericCnpj, cellphone, technician, "NOVO");
        alphanumericCnpjOrder = fixtures.device(alphanumericCnpj, cellphone, technician, "NOVO");
        percentOrder = fixtures.device(percent, ventilator, technician, "NOVO");
        underscoreOrder = fixtures.device(underscore, ventilator, technician, "NOVO");
        wildcardTwinOrder = fixtures.device(wildcardTwin, ventilator, technician, "NOVO");
        backslashOrder = fixtures.device(backslash, ventilator, technician, "NOVO");
    }

    @Nested
    class Text {

        @Test
        @DisplayName("Finds the order by a customer name typed without accents or case")
        void shouldFindByCustomerName_whenTheTermHasNoAccentAndDifferentCase() {
            assertThat(ids("JOAO")).containsExactly(joaoOrder);
            assertThat(ids("joão")).containsExactly(joaoOrder);
            assertThat(ids("zimmer")).containsExactly(alfonsoOrder);
        }

        @Test
        @DisplayName("Finds the order by a truncated word (partial, not exact)")
        void shouldFindByTruncatedWord_whenTheTermIsAPrefixOfTheStoredWord() {
            assertThat(ids("microond")).containsExactly(joaoOrder);
            assertThat(ids("britani"))
                    .containsExactlyInAnyOrder(
                            alfonsoOrder,
                            percentOrder,
                            underscoreOrder,
                            wildcardTwinOrder,
                            backslashOrder);
        }

        @Test
        @DisplayName("Every word must match, and different words may match different fields")
        void shouldRequireEveryWord_whenTheTermHasSeveralWords() {
            assertThat(ids("joão pedro")).containsExactly(joaoOrder);
            assertThat(ids("maria aparecida")).containsExactly(mariaOrder);
            assertThat(ids("alfonso ventilador")).containsExactly(alfonsoOrder);
            assertThat(ids("alfonso samsung")).isEmpty();
            assertThat(ids("joão ventilador")).isEmpty();
        }

        @Test
        @DisplayName("An unrelated term returns an empty page")
        void shouldReturnEmptyPage_whenTheTermMatchesNothing() {
            JsonPath page = search("xyzzy");

            assertThat(page.getList("content")).isEmpty();
            assertThat(page.getLong("totalElements")).isZero();
        }

        @Test
        @DisplayName("The fuzzy text combines with the structured filters")
        void shouldCombineTextWithFilters_whenBothAreGiven() {
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'AGUARDANDO' WHERE id = ?",
                    joaoOrder);

            assertThat(
                            given().spec(getAuthenticatedSpec())
                                    .queryParam("q", "microond")
                                    .queryParam("status", "NOVO")
                                    .get(PATH)
                                    .then()
                                    .statusCode(HttpStatus.OK.value())
                                    .extract()
                                    .jsonPath()
                                    .getList("content.id", Integer.class))
                    .isEmpty();
            assertThat(
                            given().spec(getAuthenticatedSpec())
                                    .queryParam("q", "microond")
                                    .queryParam("status", "AGUARDANDO")
                                    .get(PATH)
                                    .then()
                                    .statusCode(HttpStatus.OK.value())
                                    .extract()
                                    .jsonPath()
                                    .getList("content.id", Integer.class))
                    .containsExactly(joaoOrder);
        }
    }

    @Nested
    class Document {

        @ParameterizedTest(name = "finds the order of the customer with document {0}")
        @CsvSource({
            "31781477051",
            "317.814.770-51",
            "11222333000181",
            "11.222.333/0001-81",
            "12ABC34501DE35",
            "12.ABC.345/01DE-35"
        })
        @DisplayName("Finds the order by CPF or CNPJ, with and without mask")
        void shouldFindByCustomerDocument_whenTheTermIsAWholeCpfOrCnpj(String document) {
            int expected =
                    document.contains("31781477051") || document.contains("317.814")
                            ? alfonsoOrder
                            : document.contains("11222333000181") || document.contains("11.222")
                                    ? numericCnpjOrder
                                    : alphanumericCnpjOrder;

            assertThat(ids(document)).containsExactly(expected);
        }

        @Test
        @DisplayName("A document that belongs to nobody returns an empty page")
        void shouldReturnEmptyPage_whenTheDocumentDoesNotMatch() {
            assertThat(ids("11111111111")).isEmpty();
            assertThat(ids("12ABC34501DE36")).isEmpty();
            assertThat(ids("00000000000")).isEmpty();
        }
    }

    @Nested
    class Metacharacters {

        @ParameterizedTest(name = "q \"{0}\" is not a wildcard")
        @ValueSource(strings = {"%", "_", "\\", "100%", "a_b", "ending\\", "%_\\"})
        @DisplayName("LIKE metacharacters never break the search (no 500) and never amplify it")
        void shouldAnswerOk_whenTheTermHasLikeMetacharacters(String term) {
            JsonPath page = search(term);

            assertThat(page.getList("content")).isNotNull();
            assertThat(page.getLong("totalElements")).isNotNegative();
        }

        @Test
        @DisplayName("_ is literal: it matches the underscore, not any other character")
        void shouldMatchUnderscoreLiterally_whenTheTermHasAnUnderscore() {
            assertThat(ids("Oficina a_b")).containsExactly(underscoreOrder);
        }

        @Test
        @DisplayName("% is literal: it does not prevent the surrounding text from matching")
        void shouldMatchPercentLiterally_whenTheTermHasAPercentSign() {
            assertThat(ids("Loja 100%")).containsExactly(percentOrder);
            assertThat(ids("Eletrica 100%")).containsExactly(percentOrder);
        }

        @Test
        @DisplayName("\\ is literal: a trailing backslash does not raise an escape error")
        void shouldMatchBackslashLiterally_whenTheTermHasABackslash() {
            assertThat(ids("Barra \\ Invertida")).containsExactly(backslashOrder);
            assertThat(ids("Invertida")).containsExactly(backslashOrder);
        }
    }

    @Nested
    class Filters {

        @ParameterizedTest(name = "urgency={0} returns {1} orders")
        @CsvSource({"true,1", "false,8"})
        @DisplayName("Filters by the urgency flag")
        void shouldFilterByUrgency_whenTheFlagIsGiven(boolean urgency, int expected) {
            jdbcTemplate.update(
                    "UPDATE service_orders SET has_urgency = true WHERE id = ?", mariaOrder);

            assertThat(filtered(Map.of("urgency", urgency)).getLong("totalElements"))
                    .isEqualTo(expected);
        }

        @ParameterizedTest(name = "revision={0} returns {1} orders")
        @CsvSource({"true,1", "false,8"})
        @DisplayName("Filters by the revision flag")
        void shouldFilterByRevision_whenTheFlagIsGiven(boolean revision, int expected) {
            jdbcTemplate.update(
                    "UPDATE service_orders SET is_revision = true WHERE id = ?", joaoOrder);

            assertThat(filtered(Map.of("revision", revision)).getLong("totalElements"))
                    .isEqualTo(expected);
        }

        @Test
        @DisplayName("Filters by device type and brand ids")
        void shouldFilterByDeviceTypeAndBrand_whenTheIdsAreGiven() {
            Map<String, Object> ids = idsOf(joaoOrder);

            assertThat(
                            filtered(Map.of("deviceTypes", ids.get("id_type")))
                                    .getList("content.id", Integer.class))
                    .containsExactly(joaoOrder);
            assertThat(
                            filtered(Map.of("deviceBrands", ids.get("id_brand")))
                                    .getList("content.id", Integer.class))
                    .containsExactly(joaoOrder);
        }

        @Test
        @DisplayName("Filters by the entry date range, both bounds included")
        void shouldFilterByEntryDateRange_whenBothBoundsAreGiven() {
            jdbcTemplate.update(
                    "UPDATE service_orders SET entry_date = '2024-06-01 08:00:00' WHERE id = ?",
                    mariaOrder);

            assertThat(
                            filtered(
                                            Map.of(
                                                    "initialEntryDate", "2024-06-01",
                                                    "finalEntryDate", "2024-06-30"))
                                    .getList("content.id", Integer.class))
                    .containsExactly(mariaOrder);
            assertThat(
                            filtered(Map.of("initialEntryDate", "2024-07-01"))
                                    .getList("content.id", Integer.class))
                    .isEmpty();
        }

        @Test
        @DisplayName("Filters by the departure date range, both bounds included")
        void shouldFilterByDepartureDateRange_whenBothBoundsAreGiven() {
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'ENTREGUE', departure_date ="
                            + " '2024-06-01 10:00:00' WHERE id = ?",
                    mariaOrder);
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'ENTREGUE', departure_date ="
                            + " '2024-06-30 23:59:00' WHERE id = ?",
                    joaoOrder);
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'DESCARTADO', departure_date ="
                            + " '2024-05-31 23:59:59' WHERE id = ?",
                    alfonsoOrder);
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'ENTREGUE', departure_date ="
                            + " '2024-07-01 00:00:00' WHERE id = ?",
                    percentOrder);

            // Reopened order (undoClose): status is open, departure_date is NULL,
            // but service_order_history still retains the prior ENTREGUE entry.
            jdbcTemplate.update(
                    "INSERT INTO service_order_history (id_service_order, field_name, old_value,"
                            + " new_value, history_date) VALUES (?, 'device_status',"
                            + " 'EM_ANDAMENTO', 'ENTREGUE', '2024-06-18 12:00:00'::timestamp)",
                    numericCnpjOrder);

            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'ENTREGUE' WHERE id = ?",
                    underscoreOrder);
            jdbcTemplate.update(
                    "INSERT INTO service_order_history (id_service_order, field_name, old_value,"
                            + " new_value, history_date) VALUES (?, 'device_status',"
                            + " 'EM_ANDAMENTO', 'ENTREGUE', '2024-06-15 12:00:00'::timestamp)",
                    underscoreOrder);
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'DESCARTADO' WHERE id = ?",
                    backslashOrder);
            jdbcTemplate.update(
                    "INSERT INTO service_order_history (id_service_order, field_name, old_value,"
                            + " new_value, history_date) VALUES (?, 'device_status',"
                            + " 'EM_ANDAMENTO', 'DESCARTADO', '2024-06-20 12:00:00'::timestamp)",
                    backslashOrder);

            assertThat(
                            filtered(
                                            Map.of(
                                                    "initialDepartureDate", "2024-06-01",
                                                    "finalDepartureDate", "2024-06-30"))
                                    .getList("content.id", Integer.class))
                    .containsExactlyInAnyOrder(
                            mariaOrder, joaoOrder, underscoreOrder, backslashOrder)
                    .doesNotContain(numericCnpjOrder);
            assertThat(
                            filtered(Map.of("initialDepartureDate", "2024-07-01"))
                                    .getList("content.id", Integer.class))
                    .containsExactly(percentOrder);
            assertThat(
                            filtered(Map.of("finalDepartureDate", "2024-05-31"))
                                    .getList("content.id", Integer.class))
                    .containsExactly(alfonsoOrder);
        }

        @Test
        @DisplayName("Filters the attention alert by open urgent or revision orders")
        void shouldFilterByNeedsAttentionAlert_whenTheAlertIsGiven() {
            int urgentOnly = mariaOrder;
            jdbcTemplate.update(
                    "UPDATE service_orders SET has_urgency = true WHERE id = ?", urgentOnly);
            int revisionOnly = joaoOrder;
            jdbcTemplate.update(
                    "UPDATE service_orders SET is_revision = true WHERE id = ?", revisionOnly);
            int urgentRevision = alfonsoOrder;
            jdbcTemplate.update(
                    "UPDATE service_orders SET has_urgency = true, is_revision = true WHERE id = ?",
                    urgentRevision);
            int normalOpen = numericCnpjOrder;
            int closedRevision = percentOrder;
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'ENTREGUE', is_revision = true"
                            + " WHERE id = ?",
                    closedRevision);

            assertThat(
                            filtered(Map.of("alert", "NEEDS_ATTENTION"))
                                    .getList("content.id", Integer.class))
                    .containsExactlyInAnyOrder(urgentOnly, revisionOnly, urgentRevision)
                    .doesNotContain(normalOpen, closedRevision);
            assertThat(
                            filtered(Map.of("alert", "needs_attention"))
                                    .getList("content.id", Integer.class))
                    .containsExactlyInAnyOrder(urgentOnly, revisionOnly, urgentRevision);
        }

        private Map<String, Object> idsOf(int orderId) {
            return jdbcTemplate.queryForMap(
                    "SELECT bmt.id_brand, bmt.id_type FROM service_orders d"
                            + " JOIN customer_devices cd ON cd.id = d.id_customer_device"
                            + " JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type"
                            + " WHERE d.id = ?",
                    orderId);
        }
    }

    // ---------------------------------------------------------------------------------------

    private JsonPath search(String queryString) {
        return given().spec(getAuthenticatedSpec())
                .queryParam("q", queryString)
                .get(PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }

    private List<Integer> ids(String query) {
        return search(query).getList("content.id", Integer.class);
    }

    private JsonPath filtered(Map<String, Object> params) {
        return given().spec(getAuthenticatedSpec())
                .queryParams(params)
                .get(PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }
}

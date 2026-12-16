package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

class CustomerControllerIT extends AbstractIntegrationTest {

    private static final String BASE_PATH = "/v1/customer";
    private static final String ALFONSO = "Alfonso Zimmer";
    private static final String JOAO = "João Cláudio da Silva";
    private static final String LUCAS = "Lucas Ribeiro Naga";
    private static final String MARIA = "Maria Oliveira";

    @Autowired private ApplicationContext context;

    private int alfonsoId;
    private int lucasId;
    private int mariaId;
    private int joaoId;
    private int lucasSecondaryPhoneId;

    @BeforeEach
    void seedCustomers() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        alfonsoId =
                fixtures.customer(
                        ALFONSO,
                        "31781477051",
                        "masculino",
                        "zimmer@gmail.com",
                        LocalDateTime.of(2021, 4, 26, 8, 41));
        fixtures.customerPhone(alfonsoId, "4430356678", true, "Celular Principal");

        lucasId =
                fixtures.customer(
                        LUCAS,
                        "46203912042",
                        "masculino",
                        "lucas@gmail.com",
                        LocalDateTime.of(2023, 1, 6, 14, 41));
        lucasSecondaryPhoneId = fixtures.customerPhone(lucasId, "44988098766", false, "Trabalho");
        fixtures.customerPhone(lucasId, "44988255540", true, "Luiz");

        mariaId =
                fixtures.customer(
                        MARIA,
                        "98765432100",
                        "feminino",
                        "maria@gmail.com",
                        LocalDateTime.of(2023, 1, 6, 14, 41));
        fixtures.customerPhone(mariaId, "99988887777", true, "Telefone Compartilhado");

        joaoId =
                fixtures.customer(
                        JOAO,
                        "48541376060",
                        "masculino",
                        "joao@gmail.com",
                        LocalDateTime.of(2025, 1, 6, 14, 41));
        fixtures.customerPhone(joaoId, "48541376060", true, "Celular Principal");
    }

    // ------------------------------------------------------------------ search

    @Test
    @DisplayName("Rejects access without JWT")
    void shouldReturn401_whenNoJwt() {
        given().spec(SPEC)
                .get(BASE_PATH + "/" + alfonsoId)
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    @DisplayName("Empty search lists every customer ordered by name, with the main phone")
    void shouldListAllCustomers_whenSearchIsEmpty() {
        JsonPath body = search(Map.of(), HttpStatus.OK);

        assertThat(body.getList("content.name", String.class))
                .containsExactly(ALFONSO, JOAO, LUCAS, MARIA);
        assertThat(body.getList("content.mainPhone", String.class))
                .containsExactly("4430356678", "48541376060", "44988255540", "99988887777");
        assertThat(body.getInt("content[0].id")).isEqualTo(alfonsoId);
        assertThat(body.getString("content[0].cpf")).isEqualTo("31781477051");
        assertThat(body.getString("content[0].email")).isEqualTo("zimmer@gmail.com");
        assertThat(body.getString("content[0].gender")).isEqualTo("masculino");
        assertThat(body.getString("content[0].createdAt")).startsWith("2021-04-26T08:41");
        assertThat(body.getInt("totalElements")).isEqualTo(4);
        assertThat(body.getInt("totalPages")).isEqualTo(1);
        assertThat(body.getInt("size")).isEqualTo(15);
        assertThat(body.getBoolean("last")).isTrue();
    }

    @Test
    @DisplayName("Sorts customers by id ascending when there is no search")
    void shouldSortByIdAscending_whenNoSearch() {
        JsonPath body = searchById("ASC", 0, 15);

        assertThat(body.getList("content.id", Integer.class))
                .containsExactly(alfonsoId, lucasId, mariaId, joaoId);
        assertThat(body.getList("content.name", String.class))
                .containsExactly(ALFONSO, LUCAS, MARIA, JOAO);
    }

    @Test
    @DisplayName("Sorts customers by id descending when there is no search")
    void shouldSortByIdDescending_whenNoSearch() {
        JsonPath body = searchById("DESC", 0, 15);

        assertThat(body.getList("content.id", Integer.class))
                .containsExactly(joaoId, mariaId, lucasId, alfonsoId);
        assertThat(body.getList("content.name", String.class))
                .containsExactly(JOAO, MARIA, LUCAS, ALFONSO);
    }

    @Test
    @DisplayName("Sorts by id numerically when ids have different digit counts")
    void shouldSortByIdNumerically_whenIdsHaveDifferentDigitCounts() {
        int maxId =
                jdbcTemplate.queryForObject(
                        "SELECT COALESCE(MAX(id), 0) FROM customers", Integer.class);
        int boundary = 10;
        while (boundary <= maxId + 1) {
            boundary *= 10;
        }
        int lowerId = boundary - 1;
        int higherId = boundary;
        insertCustomerWithId(lowerId, "Zeta Cliente", "52998224725", "zeta@example.com");
        insertCustomerWithId(higherId, "Alpha Cliente", "11144477735", "alpha@example.com");

        JsonPath asc = searchById("ASC", 0, 15);
        JsonPath desc = searchById("DESC", 0, 15);

        assertThat(asc.getList("content.id", Integer.class))
                .containsExactly(alfonsoId, lucasId, mariaId, joaoId, lowerId, higherId);
        assertThat(desc.getList("content.id", Integer.class))
                .containsExactly(higherId, lowerId, joaoId, mariaId, lucasId, alfonsoId);
    }

    @Test
    @DisplayName("Walks all pages by id without duplicates or gaps")
    void shouldPaginateByIdOrder_withoutDuplicatesOrGaps() {
        List<Integer> ascIds = walkIdPages("ASC");
        List<Integer> descIds = walkIdPages("DESC");

        assertThat(ascIds)
                .containsExactly(alfonsoId, lucasId, mariaId, joaoId)
                .doesNotHaveDuplicates();
        assertThat(descIds)
                .containsExactly(joaoId, mariaId, lucasId, alfonsoId)
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("Keeps name relevance ahead of id ordering")
    void shouldKeepNameRelevanceAheadOfIdOrder_whenOrderingById() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        int lessRelevantId =
                fixtures.customer(
                        "Ana Paula Souza", "52998224725", "feminino", "ana.paula@example.com");
        int moreRelevantId =
                fixtures.customer("Paula", "11144477735", "feminino", "paula@example.com");

        JsonPath body =
                search(
                        Map.of("searchName", "Paula", "ordenation", ordenation("id", "ASC")),
                        HttpStatus.OK);

        assertThat(body.getList("content.id", Integer.class))
                .containsExactly(moreRelevantId, lessRelevantId);
        assertThat(body.getList("content.name", String.class))
                .containsExactly("Paula", "Ana Paula Souza");
    }

    @Test
    @DisplayName("Sorts by name ignoring accents and case, ascending and descending")
    void shouldSortByNameIgnoringAccentsAndCase_whenOrderingByName() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        int ericaId =
                fixtures.customer("Érica Lima", "52998224725", "feminino", "erica@example.com");
        int beatrizId =
                fixtures.customer(
                        "beatriz Souza", "11144477735", "feminino", "beatriz@example.com");

        JsonPath asc = search(Map.of("ordenation", ordenation("name", "ASC")), HttpStatus.OK);
        JsonPath desc = search(Map.of("ordenation", ordenation("name", "DESC")), HttpStatus.OK);

        List<String> ascNames = List.of(ALFONSO, "beatriz Souza", "Érica Lima", JOAO, LUCAS, MARIA);
        List<String> descNames = new ArrayList<>(ascNames);
        Collections.reverse(descNames);
        assertThat(asc.getList("content.name", String.class)).containsExactlyElementsOf(ascNames);
        assertThat(asc.getList("content.id", Integer.class))
                .containsExactly(alfonsoId, beatrizId, ericaId, joaoId, lucasId, mariaId);
        assertThat(desc.getList("content.name", String.class)).containsExactlyElementsOf(descNames);
    }

    @Test
    @DisplayName("Paging by name keeps equal keys together with ties by ascending id")
    void shouldPaginateByNameIgnoringAccentsAndCase_whenNamesDifferOnlyByAccentOrCase() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        int ericaAccented =
                fixtures.customer("Érica Lima", "52998224725", "feminino", "erica1@example.com");
        int ericaLower =
                fixtures.customer("erica lima", "11144477735", "feminino", "erica2@example.com");
        int ericaPlain =
                fixtures.customer("Erica Lima", "75386544020", "feminino", "erica3@example.com");
        List<Integer> tiedIds = List.of(ericaAccented, ericaLower, ericaPlain);
        List<Integer> tiedIdsAsc = tiedIds.stream().sorted().toList();

        List<Integer> ascIds = walkNamePages("ASC", 2);
        List<Integer> descIds = walkNamePages("DESC", 2);

        assertThat(ascIds)
                .hasSize(7)
                .doesNotHaveDuplicates()
                .containsExactlyInAnyOrder(
                        alfonsoId, lucasId, mariaId, joaoId, ericaAccented, ericaLower, ericaPlain);
        assertThat(descIds)
                .hasSize(7)
                .doesNotHaveDuplicates()
                .containsExactlyInAnyOrder(
                        alfonsoId, lucasId, mariaId, joaoId, ericaAccented, ericaLower, ericaPlain);
        assertThat(ascIds.stream().filter(tiedIds::contains).toList()).isEqualTo(tiedIdsAsc);
        assertThat(descIds.stream().filter(tiedIds::contains).toList()).isEqualTo(tiedIdsAsc);
    }

    @Test
    @DisplayName("Keeps name relevance ahead of name ordering")
    void shouldKeepNameRelevanceAheadOfNameOrder_whenOrderingByName() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        int lessRelevantId =
                fixtures.customer(
                        "Ana Paula Souza", "52998224725", "feminino", "ana.paula@example.com");
        int moreRelevantId =
                fixtures.customer("Paula", "11144477735", "feminino", "paula@example.com");

        JsonPath body =
                search(
                        Map.of("searchName", "Paula", "ordenation", ordenation("name", "ASC")),
                        HttpStatus.OK);

        assertThat(body.getList("content.id", Integer.class))
                .containsExactly(moreRelevantId, lessRelevantId);
        assertThat(body.getList("content.name", String.class))
                .containsExactly("Paula", "Ana Paula Souza");
    }

    @ParameterizedTest(name = "{0}=\"{1}\" -> {2}")
    @CsvSource(
            delimiter = '|',
            value = {
                "searchName|Alfonso|Alfonso Zimmer",
                "searchName|alf|Alfonso Zimmer",
                "searchName|ALF|Alfonso Zimmer",
                "searchName|Zimmer|Alfonso Zimmer",
                "searchName|João|João Cláudio da Silva",
                "searchName|NonExistentName|",
                "cpf|31781477051|Alfonso Zimmer",
                "cpf|317.814.770-51|Alfonso Zimmer",
                "cpf|00000000000|",
                "phone|4430356678|Alfonso Zimmer",
                "phone|44988098766|Lucas Ribeiro Naga",
                "phone|9999999999|",
                // Formatted phones are not normalized by the search (documented behavior).
                "phone|(44) 3035-6678|"
            })
    @DisplayName("Filters customers by name, cpf and phone")
    void shouldFilterCustomers_whenFilterIsGiven(String field, String value, String expected) {
        JsonPath body = search(Map.of(field, value), HttpStatus.OK);

        List<String> expectedNames = expected == null ? List.of() : List.of(expected);
        assertThat(body.getList("content.name", String.class)).isEqualTo(expectedNames);
        assertThat(body.getInt("totalElements")).isEqualTo(expectedNames.size());
    }

    @Test
    @DisplayName("A blank name filter does not restrict the search")
    void shouldListAllCustomers_whenNameFilterIsBlank() {
        JsonPath body = search(Map.of("searchName", ""), HttpStatus.OK);

        assertThat(body.getInt("totalElements")).isEqualTo(4);
    }

    @ParameterizedTest(name = "blank {0} matches nothing")
    @ValueSource(strings = {"cpf", "phone"})
    @DisplayName("Blank cpf and phone filters match no customer (current behavior)")
    void shouldReturnEmptyPage_whenCpfOrPhoneFilterIsBlank(String field) {
        JsonPath body = search(Map.of(field, ""), HttpStatus.OK);

        assertThat(body.getList("content")).isEmpty();
        assertThat(body.getInt("totalElements")).isZero();
    }

    @Test
    @DisplayName("Filters customers by id")
    void shouldFindCustomer_whenSearchingById() {
        JsonPath found = search(Map.of("id", lucasId), HttpStatus.OK);
        JsonPath missing = search(Map.of("id", lucasId + 9999), HttpStatus.OK);

        assertThat(found.getList("content.id", Integer.class)).containsExactly(lucasId);
        assertThat(missing.getList("content")).isEmpty();
        assertThat(missing.getInt("totalElements")).isZero();
    }

    @Test
    @DisplayName("Paginates results")
    void shouldPaginate_whenPageAndSizeAreGiven() {
        JsonPath first = search(Map.of("page", 0, "size", 2), HttpStatus.OK);
        JsonPath single = search(Map.of("page", 0, "size", 1), HttpStatus.OK);
        JsonPath beyond = search(Map.of("page", 10, "size", 5), HttpStatus.OK);

        assertThat(first.getList("content.name", String.class)).containsExactly(ALFONSO, JOAO);
        assertThat(first.getInt("totalElements")).isEqualTo(4);
        assertThat(first.getInt("totalPages")).isEqualTo(2);
        assertThat(first.getBoolean("last")).isFalse();
        assertThat(single.getInt("totalPages")).isEqualTo(4);
        assertThat(single.getList("content.name", String.class)).containsExactly(ALFONSO);
        assertThat(beyond.getList("content")).isEmpty();
        assertThat(beyond.getInt("totalElements")).isEqualTo(4);
        assertThat(beyond.getBoolean("last")).isTrue();
    }

    @ParameterizedTest(name = "page {0}, size {1} -> {2}")
    @CsvSource(
            delimiter = '|',
            value = {
                "0|0|O tamanho da página deve ser maior que zero",
                "-1|5|O número da página deve ser maior ou igual a zero",
                "0|1000|O tamanho da página deve ser no máximo 100"
            })
    @DisplayName("Rejects invalid pagination")
    void shouldReturn400_whenPaginationIsInvalid(int page, int size, String detail) {
        JsonPath body = search(Map.of("page", page, "size", size), HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("erro.validacao");
        assertThat(body.getString("detail")).isEqualTo(detail);
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "|empty string body",
                "null|null literal body",
                "{searchName: \"test\"}|malformed JSON (unquoted key)",
                "{\"page\": \"abc\"}|string instead of integer for page",
                "{\"size\": -1}|negative size"
            })
    @DisplayName("Rejects an invalid request body")
    void shouldReturn400_whenSearchBodyIsInvalid(String body, String reason) {
        given().spec(getAuthenticatedSpec())
                .body(body == null ? "" : body)
                .post(BASE_PATH + "/search")
                .then()
                .statusCode(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    @DisplayName("Rejects a search without body")
    void shouldReturn400_whenSearchHasNoBody() {
        given().spec(getAuthenticatedSpec())
                .post(BASE_PATH + "/search")
                .then()
                .statusCode(HttpStatus.BAD_REQUEST.value());
    }

    // ------------------------------------------------------------------ detail

    @Test
    @DisplayName("Finds a customer by id with phones")
    void shouldReturnCustomer_whenIdExists() {
        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .get(BASE_PATH + "/" + alfonsoId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getInt("customerId")).isEqualTo(alfonsoId);
        assertThat(body.getString("name")).isEqualTo(ALFONSO);
        assertThat(body.getString("cpf")).isEqualTo("31781477051");
        assertThat(body.getString("gender")).isEqualTo("masculino");
        assertThat(body.getString("email")).isEqualTo("zimmer@gmail.com");
        assertThat(phones(body)).containsExactly(tuple("4430356678", "Celular Principal", true));
        assertThat(body.getList("customerDevices")).isEmpty();
    }

    @Test
    @DisplayName("Returns 404 for an unknown customer")
    void shouldReturn404_whenCustomerDoesNotExist() {
        int unknown = alfonsoId + 9999;

        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .get(BASE_PATH + "/" + unknown)
                        .then()
                        .statusCode(HttpStatus.NOT_FOUND.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getString("code")).isEqualTo("entity.not.found.for.request");
        assertThat(body.getString("detail"))
                .isEqualTo("Cliente com id " + unknown + " não encontrado");
    }

    // ------------------------------------------------------------------ create

    @Test
    @DisplayName("Creates a customer with new phones")
    void shouldCreateCustomer_whenPhonesAreNew() {
        JsonPath body =
                create(
                        customerBody(
                                "João da Silva",
                                "753.865.440-20",
                                "masculino",
                                "joao@example.com",
                                phone("11999991111", "Celular Principal", true),
                                phone("11555552222", "Trabalho", false)),
                        HttpStatus.CREATED);

        assertThat(body.getInt("customerId")).isNotIn(alfonsoId, lucasId, mariaId);
        assertThat(body.getString("name")).isEqualTo("João da Silva");
        assertThat(body.getString("cpf")).isEqualTo("75386544020");
        assertThat(body.getString("gender")).isEqualTo("masculino");
        assertThat(body.getString("createdAt")).isNotBlank();
        assertThat(phones(body))
                .containsExactlyInAnyOrder(
                        tuple("11999991111", "Celular Principal", true),
                        tuple("11555552222", "Trabalho", false));
        assertThat(countCustomers()).isEqualTo(5);
    }

    @Test
    @DisplayName("Creating a customer reuses an existing phone")
    void shouldReuseExistingPhone_whenNumberAlreadyRegistered() {
        JsonPath body =
                create(
                        customerBody(
                                "Maria Oliveira Santos",
                                "753.865.440-20",
                                "feminino",
                                "maria@example.com",
                                phone("44900998877", "Pessoal", true),
                                phone("44988098766", null, false)),
                        HttpStatus.CREATED);

        List<Map<String, Object>> phones = body.getList("phones");
        Map<String, Object> reused =
                phones.stream()
                        .filter(p -> "44988098766".equals(p.get("number")))
                        .findFirst()
                        .orElseThrow();
        assertThat(((Number) reused.get("id")).intValue()).isEqualTo(lucasSecondaryPhoneId);
        assertThat(reused.get("main")).isEqualTo(false);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM phones WHERE number = '44988098766'",
                                Integer.class))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Rejects two primary phones")
    void shouldReturn400_whenCreatingWithTwoPrimaryPhones() {
        JsonPath body =
                create(
                        customerBody(
                                "Carlos Souza",
                                "753.865.440-20",
                                "masculino",
                                "carlos@example.com",
                                phone("21987654321", "Principal 1", true),
                                phone("21912345678", "Principal 2", true)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("requisicao.invalida");
        assertThat(body.getString("detail"))
                .isEqualTo("Não é possível ter mais de um telefone primário");
        assertThat(countCustomers()).isEqualTo(4);
    }

    @Test
    @DisplayName("Rejects an invalid CPF")
    void shouldReturn400_whenCreatingWithInvalidCpf() {
        JsonPath body =
                create(
                        customerBody(
                                "Cliente Teste",
                                "317.814.770-40",
                                "masculino",
                                "teste@example.com",
                                phone("1199999999", "Teste", true)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("erro.validacao");
        assertThat(body.getString("detail")).isEqualTo("Número de CPF ou CNPJ inválido");
    }

    @Test
    @DisplayName("Rejects a blank name")
    void shouldReturn400_whenCreatingWithoutName() {
        Map<String, Object> request =
                customerBody(
                        "x",
                        "753.865.440-20",
                        "masculino",
                        "teste@example.com",
                        phone("1199999999", "Teste", true));
        request.remove("name");

        JsonPath body = create(request, HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("erro.validacao");
        assertThat(body.getString("detail")).isEqualTo("must not be blank");
    }

    @Test
    @DisplayName("Rejects a customer without phones")
    void shouldReturn400_whenCreatingWithoutPhones() {
        Map<String, Object> request =
                customerBody("Cliente Teste", "753.865.440-20", "masculino", "teste@example.com");
        request.remove("phones");

        JsonPath body = create(request, HttpStatus.BAD_REQUEST);

        assertThat(body.getString("detail")).isEqualTo("must not be empty");
    }

    @Test
    @DisplayName("Rejects a CPF already in use")
    void shouldReturn409_whenCpfAlreadyExists() {
        JsonPath body =
                create(
                        customerBody(
                                "Cliente com CPF Duplicado",
                                "31781477051",
                                "masculino",
                                "duplicado@example.com",
                                phone("1199999999", "Teste", true)),
                        HttpStatus.CONFLICT);

        assertThat(body.getString("code")).isEqualTo("recurso.conflito");
        assertThat(body.getString("detail")).isEqualTo("O CPF/CNPJ informado já está em uso");
        assertThat(countCustomers()).isEqualTo(4);
    }

    @Test
    @DisplayName("Rejects a primary phone that is primary for another customer")
    void shouldReturn409_whenPrimaryPhoneBelongsToAnotherCustomer() {
        JsonPath body =
                create(
                        customerBody(
                                "Cliente com Telefone Principal Duplicado",
                                "753.865.440-20",
                                "masculino",
                                "telefone_duplicado@example.com",
                                phone("4430356678", "Teste", true)),
                        HttpStatus.CONFLICT);

        assertThat(body.getString("code")).isEqualTo("recurso.conflito");
        assertThat(body.getString("detail"))
                .isEqualTo(
                        "O número informado já está cadastrado como principal para outro cliente");
        assertThat(countCustomers()).isEqualTo(4);
    }

    // ------------------------------------------------------------------ update

    @Test
    @DisplayName("Changes the primary phone")
    void shouldChangePrimaryPhone_whenUpdating() {
        JsonPath body =
                update(
                        alfonsoId,
                        alfonso(
                                phone("4430356678", "Celular Principal", false),
                                phone("11555552222", "Novo Principal", true)),
                        HttpStatus.OK);

        assertThat(body.getInt("customerId")).isEqualTo(alfonsoId);
        assertThat(phones(body))
                .containsExactlyInAnyOrder(
                        tuple("4430356678", "Celular Principal", false),
                        tuple("11555552222", "Novo Principal", true));
    }

    @Test
    @DisplayName("Adds a secondary phone")
    void shouldAddPhone_whenUpdating() {
        JsonPath body =
                update(
                        alfonsoId,
                        alfonso(
                                phone("4430356678", "Celular Principal", true),
                                phone("11933334444", "Recados", false)),
                        HttpStatus.OK);

        assertThat(phones(body))
                .containsExactlyInAnyOrder(
                        tuple("4430356678", "Celular Principal", true),
                        tuple("11933334444", "Recados", false));
    }

    @Test
    @DisplayName("Removes a secondary phone")
    void shouldRemovePhone_whenItIsOmittedFromUpdate() {
        JsonPath body =
                update(
                        lucasId,
                        customerBody(
                                LUCAS,
                                "46203912042",
                                "masculino",
                                "lucas@gmail.com",
                                phone("44988255540", "Luiz", true)),
                        HttpStatus.OK);

        assertThat(phones(body)).containsExactly(tuple("44988255540", "Luiz", true));
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM customer_phones WHERE id_customer = ?",
                                Integer.class,
                                lucasId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Updates a phone alias")
    void shouldUpdatePhoneAlias_whenUpdating() {
        JsonPath body =
                update(
                        mariaId,
                        customerBody(
                                MARIA,
                                "98765432100",
                                "feminino",
                                "maria@gmail.com",
                                phone("99988887777", "Comercial", true)),
                        HttpStatus.OK);

        assertThat(phones(body)).containsExactly(tuple("99988887777", "Comercial", true));
    }

    @Test
    @DisplayName("Keeps the same CPF while changing other fields")
    void shouldUpdateCustomer_whenCpfIsUnchanged() {
        JsonPath body =
                update(
                        alfonsoId,
                        customerBody(
                                "Alfonso Zimmer Atualizado",
                                "31781477051",
                                "masculino",
                                "zimmer_novo@gmail.com",
                                phone("4430356678", "Celular Principal Atualizado", true)),
                        HttpStatus.OK);

        assertThat(body.getString("name")).isEqualTo("Alfonso Zimmer Atualizado");
        assertThat(body.getString("email")).isEqualTo("zimmer_novo@gmail.com");
        assertThat(body.getString("createdAt")).startsWith("2021-04-26T08:41");
        assertThat(phones(body))
                .containsExactly(tuple("4430356678", "Celular Principal Atualizado", true));
    }

    @Test
    @DisplayName("Rejects two primary phones on update")
    void shouldReturn400_whenUpdatingWithTwoPrimaryPhones() {
        JsonPath body =
                update(
                        alfonsoId,
                        alfonso(
                                phone("4430356678", "Principal 1", true),
                                phone("11999998888", "Principal 2", true)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("requisicao.invalida");
        assertThat(body.getString("detail"))
                .isEqualTo("Não é possível ter mais de um telefone primário");
    }

    @Test
    @DisplayName("Returns 404 when updating an unknown customer")
    void shouldReturn404_whenUpdatingUnknownCustomer() {
        int unknown = alfonsoId + 9999;

        JsonPath body =
                update(
                        unknown,
                        customerBody(
                                "Cliente Inexistente",
                                "45931651055",
                                "masculino",
                                "inexistente@example.com",
                                phone("1199999999", "Teste", true)),
                        HttpStatus.NOT_FOUND);

        assertThat(body.getString("detail"))
                .isEqualTo("Cliente com id " + unknown + " não encontrado");
    }

    @Test
    @DisplayName("Rejects an invalid CPF on update")
    void shouldReturn400_whenUpdatingWithInvalidCpf() {
        Map<String, Object> request =
                customerBody(
                        ALFONSO,
                        "11111111111",
                        "masculino",
                        "zimmer@gmail.com",
                        phone("4430356678", "Teste", true));

        JsonPath body = update(alfonsoId, request, HttpStatus.BAD_REQUEST);

        assertThat(body.getString("detail")).isEqualTo("Número de CPF ou CNPJ inválido");
    }

    @Test
    @DisplayName("Rejects a blank name on update")
    void shouldReturn400_whenUpdatingWithoutName() {
        Map<String, Object> request = alfonso(phone("4430356678", "Teste", true));
        request.remove("name");

        JsonPath body = update(alfonsoId, request, HttpStatus.BAD_REQUEST);

        assertThat(body.getString("detail")).isEqualTo("must not be blank");
    }

    @Test
    @DisplayName("Rejects duplicate phone numbers in the same request")
    void shouldReturn400_whenUpdatingWithDuplicatePhoneNumbers() {
        JsonPath body =
                update(
                        alfonsoId,
                        alfonso(
                                phone("4430356678", "Teste", true),
                                phone("4430356678", "Teste 2", false)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("detail"))
                .isEqualTo("Não é possível ter telefones com números iguais");
    }

    @Test
    @DisplayName("Rejects a phone number with the wrong length")
    void shouldReturn400_whenUpdatingWithInvalidPhoneNumber() {
        JsonPath body =
                update(
                        alfonsoId,
                        alfonso(phone("449995675", "Inválido", true)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("detail"))
                .isEqualTo("Número de telefone deve ter entre 10 e 11 dígitos");
    }

    @Test
    @DisplayName("Rejects a CPF that belongs to another customer")
    void shouldReturn409_whenUpdatingWithCpfOfAnotherCustomer() {
        Map<String, Object> request = alfonso(phone("4430356678", "Teste", true));
        request.put("cpf", "46203912042");

        JsonPath body = update(alfonsoId, request, HttpStatus.CONFLICT);

        assertThat(body.getString("code")).isEqualTo("recurso.conflito");
        assertThat(body.getString("detail")).isEqualTo("O CPF/CNPJ informado já está em uso");
    }

    // -------------------------------------------------------------- cpf/cnpj

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "12.ABC.345/01DE-35|12ABC34501DE35",
                "12abc34501de35|12ABC34501DE35",
                "11.222.333/0001-81|11222333000181",
                "11222333000181|11222333000181"
            })
    @DisplayName("Normalizes a CNPJ to [0-9A-Z] and stores it without gender")
    void shouldCreateCnpjCustomer_whenDocumentIsValid(String document, String normalized) {
        JsonPath body =
                create(
                        customerBody(
                                "Empresa Teste",
                                document,
                                "masculino",
                                "empresa@example.com",
                                phone("11999990001", "Comercial", true)),
                        HttpStatus.CREATED);

        int customerId = body.getInt("customerId");
        assertThat(body.getString("cpf")).isEqualTo(normalized);
        assertThat(body.getString("gender")).isEmpty();
        assertThat(genderInDatabase(customerId)).isNull();
    }

    @Test
    @DisplayName("Creates a CNPJ customer when gender is omitted")
    void shouldCreateCnpjCustomer_whenGenderIsOmitted() {
        JsonPath body =
                create(
                        customerBody(
                                "Empresa Sem Sexo",
                                "12.ABC.345/01DE-35",
                                null,
                                "semsexo@example.com",
                                phone("11999990002", "Comercial", true)),
                        HttpStatus.CREATED);

        assertThat(body.getString("cpf")).isEqualTo("12ABC34501DE35");
        assertThat(body.getString("gender")).isEmpty();
    }

    @ParameterizedTest(name = "gender \"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    @DisplayName("Rejects a CPF without gender")
    void shouldReturn400_whenCpfHasNoGender(String gender) {
        JsonPath body =
                create(
                        customerBody(
                                "Cliente Sem Sexo",
                                "753.865.440-20",
                                gender,
                                "cpf_sem_sexo@example.com",
                                phone("11999990003", "Celular", true)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("requisicao.invalida");
        assertThat(body.getString("detail"))
                .isEqualTo("O sexo é obrigatório para clientes com CPF");
        assertThat(countCustomers()).isEqualTo(4);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                "52998224724", // CPF with wrong check digit
                "11222333000182", // numeric CNPJ with wrong check digit
                "12ABC34501DE36", // alphanumeric CNPJ with wrong check digit
                "12ABC34501DE3A", // letter in a check digit
                "11111111111", // CPF with every digit equal
                "00000000000000", // CNPJ with every character equal
                "AAAAAAAAAAAAAA", // CNPJ with every letter equal
                "123", // too short
                "123456789012345" // too long
            })
    @DisplayName("Rejects an invalid CPF/CNPJ")
    void shouldReturn400_whenDocumentIsInvalid(String document) {
        JsonPath body =
                create(
                        customerBody(
                                "Cliente Documento Inválido",
                                document,
                                "masculino",
                                "invalido@example.com",
                                phone("11999990004", "Celular", true)),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("erro.validacao");
        assertThat(body.getString("detail")).isEqualTo("Número de CPF ou CNPJ inválido");
        assertThat(countCustomers()).isEqualTo(4);
    }

    @Test
    @DisplayName("Rejects a CNPJ already in use, comparing the normalized value")
    void shouldReturn409_whenCnpjAlreadyExists() {
        create(
                customerBody(
                        "Empresa Um",
                        "12.ABC.345/01DE-35",
                        null,
                        "empresa_um@example.com",
                        phone("11999990005", "Comercial", true)),
                HttpStatus.CREATED);

        JsonPath body =
                create(
                        customerBody(
                                "Empresa Dois",
                                "12abc34501de35",
                                null,
                                "empresa_dois@example.com",
                                phone("11999990006", "Comercial", true)),
                        HttpStatus.CONFLICT);

        assertThat(body.getString("code")).isEqualTo("recurso.conflito");
        assertThat(body.getString("detail")).isEqualTo("O CPF/CNPJ informado já está em uso");
        assertThat(countCustomers()).isEqualTo(5);
    }

    @Test
    @DisplayName("Finds a CNPJ customer by the search and detail endpoints")
    void shouldFindCnpjCustomer_whenSearching() {
        int cnpjCustomerId =
                create(
                                customerBody(
                                        "Empresa Buscável",
                                        "12.ABC.345/01DE-35",
                                        null,
                                        "buscavel@example.com",
                                        phone("11999990007", "Comercial", true)),
                                HttpStatus.CREATED)
                        .getInt("customerId");

        JsonPath formattedSearch = search(Map.of("cpf", "12.ABC.345/01DE-35"), HttpStatus.OK);
        JsonPath lowercaseSearch = search(Map.of("cpf", "12abc34501de35"), HttpStatus.OK);
        JsonPath detail =
                given().spec(getAuthenticatedSpec())
                        .get(BASE_PATH + "/" + cnpjCustomerId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(formattedSearch.getList("content.id", Integer.class))
                .containsExactly(cnpjCustomerId);
        assertThat(lowercaseSearch.getList("content.id", Integer.class))
                .containsExactly(cnpjCustomerId);
        assertThat(formattedSearch.getString("content[0].gender")).isEmpty();
        assertThat(detail.getString("cpf")).isEqualTo("12ABC34501DE35");
        assertThat(detail.getString("gender")).isEmpty();
    }

    // ------------------------------------------------------------------ notes

    @Test
    @DisplayName("Stores and returns customer notes on create, detail, search and lookup")
    void shouldStoreNotes_whenCustomerIsCreated() {
        String notes = "Prefere contato por WhatsApp; só retira à tarde";
        JsonPath created =
                create(
                        withNotes(
                                customerBody(
                                        "Cliente Observado",
                                        "753.865.440-20",
                                        "masculino",
                                        "observado@example.com",
                                        phone("11999990008", "Celular", true)),
                                notes),
                        HttpStatus.CREATED);

        int customerId = created.getInt("customerId");
        JsonPath detail =
                given().spec(getAuthenticatedSpec())
                        .get(BASE_PATH + "/" + customerId)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();
        JsonPath search = search(Map.of("id", customerId), HttpStatus.OK);
        JsonPath lookup = lookup("Cliente Observado");
        JsonPath jpaDetail =
                given().spec(getAuthenticatedSpec())
                        .get(BASE_PATH + "/" + customerId + "/jpa")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(created.getString("notes")).isEqualTo(notes);
        assertThat(detail.getString("notes")).isEqualTo(notes);
        assertThat(jpaDetail.getString("notes")).isEqualTo(notes);
        assertThat(jpaDetail.getString("gender")).isEqualTo("masculino");
        assertThat(search.getString("content[0].notes")).isEqualTo(notes);
        assertThat(lookup.getString("content[0].notes")).isEqualTo(notes);
        assertThat(lookup.getString("content[0].matchedBy")).isEqualTo("CUSTOMER");
    }

    @Test
    @DisplayName("Updates and clears customer notes")
    void shouldUpdateNotes_whenCustomerIsUpdated() {
        String notes = "Cobrar antes de entregar";
        create(
                withNotes(
                        customerBody(
                                "Cliente Observado",
                                "753.865.440-20",
                                "masculino",
                                "observado@example.com",
                                phone("11999990009", "Celular", true)),
                        notes),
                HttpStatus.CREATED);

        JsonPath updated =
                update(
                        alfonsoId,
                        withNotes(
                                alfonso(phone("4430356678", "Celular Principal", true)),
                                "Só retira à tarde"),
                        HttpStatus.OK);
        JsonPath cleared =
                update(
                        alfonsoId,
                        alfonso(phone("4430356678", "Celular Principal", true)),
                        HttpStatus.OK);

        assertThat(updated.getString("notes")).isEqualTo("Só retira à tarde");
        assertThat(cleared.getString("notes")).isNull();
    }

    @Test
    @DisplayName("Accepts exactly 500 characters of notes")
    void shouldAccept500CharactersOfNotes() {
        String notes = "x".repeat(500);

        JsonPath body =
                create(
                        withNotes(
                                customerBody(
                                        "Cliente Observado",
                                        "753.865.440-20",
                                        "masculino",
                                        "observado@example.com",
                                        phone("11999990010", "Celular", true)),
                                notes),
                        HttpStatus.CREATED);

        assertThat(body.getString("notes")).hasSize(500);
    }

    @Test
    @DisplayName("Rejects notes longer than 500 characters")
    void shouldReturn400_whenNotesExceed500Characters() {
        String notes = "x".repeat(501);

        JsonPath body =
                create(
                        withNotes(
                                customerBody(
                                        "Cliente Observado",
                                        "753.865.440-20",
                                        "masculino",
                                        "observado@example.com",
                                        phone("11999990011", "Celular", true)),
                                notes),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("erro.validacao");
        assertThat(body.getString("detail"))
                .isEqualTo("A observação deve ter no máximo 500 caracteres");
        assertThat(countCustomers()).isEqualTo(4);
    }

    // ----------------------------------------------------------------- helpers

    private JsonPath search(Map<String, Object> params, HttpStatus expected) {
        return given().spec(getAuthenticatedSpec())
                .body(params)
                .post(BASE_PATH + "/search")
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath searchById(String direction, int page, int size) {
        return search(
                Map.of(
                        "page", page,
                        "size", size,
                        "ordenation", ordenation("id", direction)),
                HttpStatus.OK);
    }

    private List<Integer> walkIdPages(String direction) {
        int totalPages = searchById(direction, 0, 2).getInt("totalPages");
        assertThat(totalPages).isEqualTo(2);
        List<Integer> ids = new ArrayList<>();
        for (int page = 0; page < totalPages; page++) {
            JsonPath body = searchById(direction, page, 2);
            assertThat(body.getInt("size")).isEqualTo(2);
            ids.addAll(body.getList("content.id", Integer.class));
        }
        return ids;
    }

    private List<Integer> walkNamePages(String direction, int size) {
        JsonPath first =
                search(
                        Map.of(
                                "page",
                                0,
                                "size",
                                size,
                                "ordenation",
                                ordenation("name", direction)),
                        HttpStatus.OK);
        int totalPages = first.getInt("totalPages");
        List<Integer> ids = new ArrayList<>();
        for (int page = 0; page < totalPages; page++) {
            JsonPath body =
                    search(
                            Map.of(
                                    "page",
                                    page,
                                    "size",
                                    size,
                                    "ordenation",
                                    ordenation("name", direction)),
                            HttpStatus.OK);
            ids.addAll(body.getList("content.id", Integer.class));
        }
        return ids;
    }

    private static Map<String, Object> ordenation(String field, String direction) {
        return Map.of("orderByField", field, "orderByDirection", direction);
    }

    private void insertCustomerWithId(int id, String name, String cpf, String email) {
        jdbcTemplate.update(
                "INSERT INTO customers (id, name, created_at, cpf, gender, email)"
                        + " VALUES (?, ?, CURRENT_TIMESTAMP, ?, 'feminino', ?)",
                id,
                name,
                cpf,
                email);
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

    private String genderInDatabase(int customerId) {
        return jdbcTemplate.queryForObject(
                "SELECT gender FROM customers WHERE id = ?", String.class, customerId);
    }

    private JsonPath create(Map<String, Object> body, HttpStatus expected) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .post(BASE_PATH)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath update(int id, Map<String, Object> body, HttpStatus expected) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .put(BASE_PATH + "/{id}", id)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private int countCustomers() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customers", Integer.class);
    }

    private static List<org.assertj.core.groups.Tuple> phones(JsonPath body) {
        List<Map<String, Object>> phones = body.getList("phones");
        return phones.stream()
                .map(p -> tuple(p.get("number"), p.get("name"), p.get("main")))
                .toList();
    }

    private static Map<String, Object> alfonso(Map<String, Object>... phones) {
        return customerBody(ALFONSO, "31781477051", "masculino", "zimmer@gmail.com", phones);
    }

    @SafeVarargs
    private static Map<String, Object> customerBody(
            String name, String cpf, String gender, String email, Map<String, Object>... phones) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("cpf", cpf);
        body.put("gender", gender);
        body.put("email", email);
        if (phones.length > 0) {
            body.put("phones", new ArrayList<>(List.of(phones)));
        }
        return body;
    }

    private static Map<String, Object> phone(String number, String name, boolean primary) {
        Map<String, Object> phone = new HashMap<>();
        phone.put("number", number);
        if (name != null) {
            phone.put("name", name);
        }
        phone.put("isPrimary", primary);
        return phone;
    }

    private static Map<String, Object> withNotes(Map<String, Object> body, String notes) {
        body.put("notes", notes);
        return body;
    }
}

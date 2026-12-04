package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.enums.NotificationTemplateKey;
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

class NotificationTemplateControllerIT extends AbstractIntegrationTest {

    private static final String BASE_PATH = "/v1/notification-templates";
    private static final String CREATED_KEY = "SERVICE_ORDER_CREATED";
    private static final String READY_KEY = "SERVICE_ORDER_READY";

    @Autowired private ApplicationContext context;

    @BeforeEach
    void seedData() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        // The cleaner truncates every table between tests, including the migration seeds.
        // Templates start disabled (migration default), so each test begins from that state.
        for (NotificationTemplateKey key : NotificationTemplateKey.values()) {
            fixtures.notificationTemplate(key.name(), key.defaultBody(), false);
        }
    }

    @Test
    @DisplayName("Rejects access without JWT")
    void shouldReturn401_whenNoJwt() {
        given().spec(SPEC).get(BASE_PATH).then().statusCode(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    @DisplayName("Lists both templates with the migration default (disabled)")
    void shouldListSeededTemplates() {
        JsonPath body =
                given().spec(getAuthenticatedSpec())
                        .get(BASE_PATH)
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(body.getList("key")).containsExactly(CREATED_KEY, READY_KEY);
        for (NotificationTemplateKey key : NotificationTemplateKey.values()) {
            int index = body.getList("key").indexOf(key.name());
            assertThat(body.getString("[" + index + "].body"))
                    .as("seed da migration deve bater com o texto padrão de " + key)
                    .isEqualTo(key.defaultBody());
            assertThat(body.getString("[" + index + "].defaultBody")).isEqualTo(key.defaultBody());
            assertThat(body.getBoolean("[" + index + "].enabled")).isFalse();
            assertThat(body.getString("[" + index + "].updatedAt")).isNotBlank();
        }
    }

    @Test
    @DisplayName("Finds a template by key ignoring the key case")
    void shouldFindTemplateByKeyIgnoringCase() {
        JsonPath body = find("service_order_ready", HttpStatus.OK);

        assertThat(body.getString("key")).isEqualTo(READY_KEY);
        assertThat(body.getString("body"))
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_READY.defaultBody());
    }

    @Test
    @DisplayName("Returns 404 for an unknown template")
    void shouldReturn404_whenTemplateDoesNotExist() {
        JsonPath body = find("UNKNOWN", HttpStatus.NOT_FOUND);

        assertThat(body.getString("code")).isEqualTo("entity.not.found.for.request");
        assertThat(body.getString("detail"))
                .isEqualTo("Template de notificação \"UNKNOWN\" não encontrado");
    }

    @Test
    @DisplayName("Edits the body and toggles the template")
    void shouldUpdateBodyAndToggleEnabled() {
        JsonPath updated =
                update(
                        CREATED_KEY,
                        Map.of("body", "Olá {cliente}, seu {aparelho} chegou!", "enabled", true),
                        HttpStatus.OK);

        assertThat(updated.getString("body")).isEqualTo("Olá {cliente}, seu {aparelho} chegou!");
        assertThat(updated.getBoolean("enabled")).isTrue();
        assertThat(updated.getString("defaultBody"))
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_CREATED.defaultBody());

        JsonPath persisted = find(CREATED_KEY, HttpStatus.OK);
        assertThat(persisted.getString("body")).isEqualTo("Olá {cliente}, seu {aparelho} chegou!");
        assertThat(persisted.getBoolean("enabled")).isTrue();
    }

    @Test
    @DisplayName("Restores the default body keeping the toggle")
    void shouldRestoreDefaultBody() {
        update(CREATED_KEY, Map.of("body", "texto personalizado", "enabled", true), HttpStatus.OK);

        JsonPath restored = update(CREATED_KEY, Map.of("restoreDefault", true), HttpStatus.OK);

        assertThat(restored.getString("body"))
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_CREATED.defaultBody());
        assertThat(restored.getBoolean("enabled")).isTrue();
    }

    @Test
    @DisplayName("Rejects an update without any field")
    void shouldReturn400_whenNoFieldIsInformed() {
        JsonPath body = update(CREATED_KEY, Map.of(), HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("requisicao.invalida");
        assertThat(body.getString("detail"))
                .isEqualTo(
                        "Informe ao menos um campo para atualizar: body, enabled ou restoreDefault");
    }

    @Test
    @DisplayName("Rejects a blank body")
    void shouldReturn400_whenBodyIsBlank() {
        JsonPath body = update(CREATED_KEY, Map.of("body", "   "), HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("requisicao.invalida");
        assertThat(body.getString("detail")).isEqualTo("O texto do template não pode ser vazio");
    }

    @Test
    @DisplayName("Rejects body together with restoreDefault")
    void shouldReturn400_whenBodyAndRestoreDefaultAreInformed() {
        JsonPath body =
                update(
                        CREATED_KEY,
                        Map.of("body", "novo", "restoreDefault", true),
                        HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("requisicao.invalida");
        assertThat(body.getString("detail"))
                .isEqualTo("Informe body ou restoreDefault, mas não os dois juntos");
    }

    @Test
    @DisplayName("Rejects a body above the size limit")
    void shouldReturn400_whenBodyExceedsLimit() {
        JsonPath body =
                update(CREATED_KEY, Map.of("body", "a".repeat(1001)), HttpStatus.BAD_REQUEST);

        assertThat(body.getString("code")).isEqualTo("erro.validacao");
        assertThat(body.getString("detail"))
                .isEqualTo("O texto do template deve ter no máximo 1000 caracteres");
    }

    private JsonPath find(String key, HttpStatus expected) {
        return given().spec(getAuthenticatedSpec())
                .get(BASE_PATH + "/{key}", key)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath update(String key, Map<String, Object> request, HttpStatus expected) {
        return given().spec(getAuthenticatedSpec())
                .body(request)
                .put(BASE_PATH + "/{key}", key)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }
}

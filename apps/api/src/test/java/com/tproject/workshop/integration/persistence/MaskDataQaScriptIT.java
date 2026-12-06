package com.tproject.workshop.integration.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Runs {@code scripts/sql/mask_data_qa.sql} against an isolated schema migrated to the latest
 * version (V26+) with data, and checks that the same sensitive columns are masked as before the
 * contraction, now read through {@code service_orders} and {@code customer_devices}.
 */
class MaskDataQaScriptIT extends AbstractIntegrationTest {

    private static final String SCHEMA = "mask_data_qa_test";
    private static final String ORIGINAL_TOKEN = "00000000-0000-0000-0000-000000000001";

    @Autowired private DataSource dataSource;

    @AfterEach
    void dropIsolatedSchema() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }

    @Test
    void shouldMaskSensitiveColumnsWithoutError_whenRunAgainstTheLatestSchema() throws Exception {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA);
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/postgresql")
                .schemas(SCHEMA)
                .defaultSchema(SCHEMA)
                .initSql("SET search_path TO " + SCHEMA + ", public")
                .load()
                .migrate();
        seed();

        runMaskScript();

        Map<String, Object> person = row("SELECT * FROM %s.customers WHERE id = 1");
        assertThat(person.get("name")).isEqualTo("QA Customer 1");
        assertThat(person.get("email")).isEqualTo("customer_1@qa.local");
        assertThat((String) person.get("cpf"))
                .isNotEqualTo("31781477051")
                .matches("\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}");
        assertThat(person.get("gender")).isEqualTo("M");
        assertThat(person.get("notes")).isNull();

        Map<String, Object> company = row("SELECT * FROM %s.customers WHERE id = 2");
        assertThat(company.get("name")).isEqualTo("QA Customer 2");
        assertThat((String) company.get("cpf"))
                .isNotEqualTo("11222333000181")
                .matches("\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2}");
        assertThat(company.get("gender")).isNull();

        assertThat(
                        jdbcTemplate.queryForObject(
                                ("SELECT count(*) FROM %s.phones WHERE number NOT LIKE '119%%'"
                                                + " OR alias IS DISTINCT FROM 'QA Phone ' || id")
                                        .formatted(SCHEMA),
                                Integer.class))
                .isZero();
        // Contacts take the masked main phone of the order's customer (through its physical
        // device), or any phone of that customer when there is no main one.
        assertThat(contactPhone(1)).isEqualTo(phoneNumber(1));
        assertThat(contactPhone(2)).isEqualTo(phoneNumber(2));

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM "
                                        + SCHEMA
                                        + ".service_orders"
                                        + " WHERE public_token = '"
                                        + ORIGINAL_TOKEN
                                        + "'::uuid",
                                Integer.class))
                .isZero();
        Map<String, Object> apiKey = row("SELECT * FROM %s.api_keys WHERE id = 1");
        assertThat(apiKey.get("active")).isEqualTo(false);
        assertThat(apiKey.get("key_value")).isEqualTo("revoked_prod_key_1");
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM " + SCHEMA + ".refresh_tokens",
                                Integer.class))
                .isZero();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM pg_proc WHERE pronamespace = ?::regnamespace"
                                        + " AND proname IN ('generate_valid_cpf',"
                                        + " 'generate_valid_cnpj')",
                                Integer.class,
                                SCHEMA))
                .isZero();
    }

    @Test
    void shouldFailLoudly_whenRunAgainstASchemaBeforeV26() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA);
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/postgresql")
                .schemas(SCHEMA)
                .defaultSchema(SCHEMA)
                .initSql("SET search_path TO " + SCHEMA + ", public")
                .target("25")
                .load()
                .migrate();

        assertThatThrownBy(this::runMaskScript)
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("dump anterior a V26");
    }

    private void seed() {
        String s = SCHEMA;
        jdbcTemplate.execute(
                ("INSERT INTO %1$s.customers (id, name, cpf, gender, email, notes) VALUES"
                                + " (1, 'Maria Real', '31781477051', 'M', 'maria@real.com',"
                                + " 'Mora na rua X'),"
                                + " (2, 'Empresa Real', '11222333000181', 'M', 'empresa@real.com',"
                                + " NULL);"
                                + " INSERT INTO %1$s.phones (id, number, alias) VALUES"
                                + " (1, '44999990001', 'Casa'), (2, '44999990002', 'Loja');"
                                + " INSERT INTO %1$s.customer_phones (id_customer, id_phone, is_main)"
                                + " VALUES (1, 1, true), (2, 2, false);"
                                + " INSERT INTO %1$s.types (id, type) VALUES (1, 'Celular');"
                                + " INSERT INTO %1$s.brands (id, brand) VALUES (1, 'Samsung');"
                                + " INSERT INTO %1$s.models (id, model) VALUES (1, 'A54');"
                                + " INSERT INTO %1$s.brands_models_types (id, id_brand, id_model,"
                                + " id_type) VALUES (1, 1, 1, 1);"
                                + " INSERT INTO %1$s.customer_devices (id, id_customer,"
                                + " id_brand_model_type, color_ids) VALUES (10, 1, 1, '{}'),"
                                + " (20, 2, 1, '{}');"
                                + " INSERT INTO %1$s.service_orders (id, id_customer_device,"
                                + " device_status, entry_date, problem, has_urgency, is_revision,"
                                + " public_token) VALUES"
                                + " (1, 10, 'NOVO', now(), 'Tela', false, false, '"
                                + ORIGINAL_TOKEN
                                + "'),"
                                + " (2, 20, 'NOVO', now(), 'Bateria', false, false,"
                                + " gen_random_uuid());"
                                + " INSERT INTO %1$s.customer_contact (id, id_service_order, phone,"
                                + " type, last_contact, device_status) VALUES"
                                + " (1, 1, '44999990001', 'ligacao', now(), 'NOVO'),"
                                + " (2, 2, NULL, 'ligacao', now(), 'NOVO');"
                                + " INSERT INTO %1$s.api_keys (id, key_value, client_name,"
                                + " user_identifier, platform) VALUES (1, 'prod_hash', 'prod',"
                                + " 'prod_user', 'MOBILE');"
                                + " INSERT INTO %1$s.refresh_tokens (token, api_key_id, expires_at)"
                                + " VALUES ('prod_refresh', 1, now() + interval '1 day');")
                        .formatted(s));
    }

    /**
     * Runs the script as psql would: simple query protocol (statements run one by one, so the V26
     * guard fires before later statements are analysed) on a dedicated connection, with the
     * isolated schema alone on the search path.
     */
    private void runMaskScript() throws IOException, SQLException {
        String script = Files.readString(maskScript());
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        Properties props = new Properties();
        props.setProperty("user", pool.getUsername());
        props.setProperty("password", pool.getPassword());
        props.setProperty("preferQueryMode", "simple");
        try (Connection connection = DriverManager.getConnection(pool.getJdbcUrl(), props);
                Statement statement = connection.createStatement()) {
            // Only the isolated schema: falling back to public (already on V26) would hide the
            // guard.
            statement.execute("SET search_path TO " + SCHEMA);
            statement.execute(script);
        }
    }

    private static Path maskScript() {
        Path dir = Paths.get("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("scripts/sql/mask_data_qa.sql");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("scripts/sql/mask_data_qa.sql not found");
    }

    private Map<String, Object> row(String sql) {
        return jdbcTemplate.queryForMap(sql.formatted(SCHEMA));
    }

    private String contactPhone(int id) {
        return jdbcTemplate.queryForObject(
                "SELECT phone FROM " + SCHEMA + ".customer_contact WHERE id = ?", String.class, id);
    }

    private String phoneNumber(int id) {
        return jdbcTemplate.queryForObject(
                "SELECT number FROM " + SCHEMA + ".phones WHERE id = ?", String.class, id);
    }
}

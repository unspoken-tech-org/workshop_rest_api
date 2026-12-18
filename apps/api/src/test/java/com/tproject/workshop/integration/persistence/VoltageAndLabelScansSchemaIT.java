package com.tproject.workshop.integration.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;

/** V28 (WORKS-161): customer_devices.voltage CHECK, serial expression index and label_scans. */
class VoltageAndLabelScansSchemaIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
    }

    @Test
    @DisplayName("customer_devices.voltage is nullable varchar(20) with CHECK of enum values")
    void shouldEnforceVoltageColumnCheckConstraint() {
        Map<String, Object> column =
                jdbcTemplate.queryForMap(
                        """
                        SELECT data_type, character_maximum_length, is_nullable
                        FROM information_schema.columns
                        WHERE table_schema = current_schema()
                          AND table_name = 'customer_devices'
                          AND column_name = 'voltage'
                        """);
        assertThat(column.get("data_type")).isEqualTo("character varying");
        assertThat(column.get("character_maximum_length")).isEqualTo(20);
        assertThat(column.get("is_nullable")).isEqualTo("YES");

        String checkDefinition =
                jdbcTemplate.queryForObject(
                        """
                        SELECT pg_get_constraintdef(oid)
                        FROM pg_constraint
                        WHERE conname = 'ck_customer_devices_voltage'
                          AND connamespace = current_schema()::regnamespace
                        """,
                        String.class);
        assertThat(checkDefinition)
                .contains("V127")
                .contains("V220")
                .contains("BIVOLT")
                .contains("BATTERY_DC");

        int customerId = fixtures.customer("Schema Cliente");
        int brandModelTypeId = fixtures.anyBrandModelType();
        int deviceId =
                jdbcTemplate.queryForObject(
                        """
                        INSERT INTO customer_devices (id_customer, id_brand_model_type, color_ids, voltage)
                        VALUES (?, ?, '{}'::int[], 'V127') RETURNING id
                        """,
                        Integer.class,
                        customerId,
                        brandModelTypeId);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT voltage FROM customer_devices WHERE id = ?",
                                String.class,
                                deviceId))
                .isEqualTo("V127");

        assertThatThrownBy(() ->
                        jdbcTemplate.update(
                                "UPDATE customer_devices SET voltage = 'INVALID' WHERE id = ?",
                                deviceId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("V28 adds label_scans columns, indexes and ON DELETE SET NULL FK")
    void shouldHaveLabelScansSchemaAndIndexes() {
        List<String> columns =
                jdbcTemplate.queryForList(
                        """
                        SELECT column_name
                        FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = 'label_scans'
                        ORDER BY column_name
                        """,
                        String.class);
        assertThat(columns)
                .containsExactlyInAnyOrder(
                        "id",
                        "id_customer",
                        "extracted",
                        "suggestion",
                        "llm_model",
                        "latency_ms",
                        "tokens_in",
                        "tokens_out",
                        "cost_micros",
                        "consumed_at",
                        "id_customer_device",
                        "saved_snapshot",
                        "sample_saved_at",
                        "sample_sha256",
                        "sample_size_bytes",
                        "sample_content_type",
                        "sample_trigger_reason",
                        "sample_quality_issue",
                        "sample_expires_at",
                        "created_at");

        List<String> indexes =
                jdbcTemplate.queryForList(
                        """
                        SELECT indexname FROM pg_indexes
                        WHERE schemaname = current_schema() AND tablename = 'label_scans'
                        """,
                        String.class);
        assertThat(indexes)
                .contains(
                        "ix_label_scans_created_at",
                        "ix_label_scans_id_customer_device",
                        "ix_label_scans_sample_expires_at");
        String partialIndexDefinition =
                jdbcTemplate.queryForObject(
                        """
                        SELECT indexdef FROM pg_indexes
                        WHERE schemaname = current_schema()
                          AND indexname = 'ix_label_scans_sample_expires_at'
                        """,
                        String.class);
        assertThat(partialIndexDefinition).contains("WHERE (sample_expires_at IS NOT NULL)");

        String deleteRule =
                jdbcTemplate.queryForObject(
                        """
                        SELECT rc.delete_rule
                        FROM information_schema.referential_constraints rc
                        WHERE rc.constraint_schema = current_schema()
                          AND rc.constraint_name = 'fk_label_scans_customer_devices'
                        """,
                        String.class);
        assertThat(deleteRule).isEqualTo("SET NULL");

        String serialIndexDefinition =
                jdbcTemplate.queryForObject(
                        """
                        SELECT indexdef FROM pg_indexes
                        WHERE schemaname = current_schema()
                          AND tablename = 'customer_devices'
                          AND indexname = 'ix_customer_devices_serial_number_normalized'
                        """,
                        String.class);
        assertThat(serialIndexDefinition).contains("lower").contains("serial_number");
    }
}

package com.tproject.workshop.integration.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Verifies Flyway migrations against real pre-existing data in an isolated schema (I9), ensuring
 * N-1 to N upgrades preserve existing rows and data-reconciliation migrations behave as expected.
 */
class FlywayMigrationIT extends AbstractIntegrationTest {

    private static final String TEST_SCHEMA = "flyway_migration_test";
    private static final String MIGRATIONS_LOCATION = "classpath:db/migration/postgresql";

    /**
     * The tests of migrations before the contraction (V26) assert the legacy names they created, so
     * they stop at the last version that still has them.
     */
    private static final String LAST_VERSION_BEFORE_CONTRACTION = "25";

    @Autowired private DataSource dataSource;

    @AfterEach
    void dropIsolatedSchema() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void shouldMigrateFromPreviousVersionToLatestPreservingExistingData() {
        recreateIsolatedSchema();

        Flyway discovery = configureFlyway(null);
        List<MigrationInfo> migrations =
                Arrays.stream(discovery.info().all())
                        .sorted(Comparator.comparing(MigrationInfo::getVersion))
                        .toList();
        assertThat(migrations).hasSizeGreaterThanOrEqualTo(2);

        MigrationVersion previousVersion = migrations.get(migrations.size() - 2).getVersion();
        MigrationVersion latestVersion = migrations.get(migrations.size() - 1).getVersion();

        configureFlyway(previousVersion.getVersion()).migrate();

        seedPostContractionRowsInIsolatedSchema();

        MigrateResult upgradeResult =
                configureFlyway(MigrationVersion.LATEST.getVersion()).migrate();

        assertThat(upgradeResult.migrationsExecuted).isEqualTo(1);
        assertThat(upgradeResult.targetSchemaVersion).isEqualTo(latestVersion.getVersion());

        Integer customerCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM "
                                + TEST_SCHEMA
                                + ".customers WHERE cpf = '31781477051'",
                        Integer.class);
        Integer deviceCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM "
                                + TEST_SCHEMA
                                + ".service_orders WHERE problem = 'Tela trincada'",
                        Integer.class);
        Integer paymentCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM "
                                + TEST_SCHEMA
                                + ".payments WHERE payment_value = 150.00",
                        Integer.class);
        String apiKeyName =
                jdbcTemplate.queryForObject(
                        "SELECT client_name FROM " + TEST_SCHEMA + ".api_keys WHERE id = 1",
                        String.class);

        assertThat(customerCount).isEqualTo(1);
        assertThat(deviceCount).isEqualTo(1);
        assertThat(paymentCount).isEqualTo(1);
        assertThat(apiKeyName).isEqualTo("legacy_client");
        assertThat(
                        jdbcTemplate.queryForList(
                                "SELECT id_technician FROM "
                                        + TEST_SCHEMA
                                        + ".service_order_history",
                                Integer.class))
                .containsExactly((Integer) null);
    }

    @Test
    void shouldReconcileBudgetFeeCollectedWhenMigratingThroughV16WithData() {
        recreateIsolatedSchema();

        configureFlyway("15").migrate();
        seedBaselineRowsInIsolatedSchema();

        // Second device has budget_fee = 50.00 but no taxa_orcamento payment.
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".devices (id, id_customer, id_brand_model_type, device_status, entry_date, problem, budget_fee, budget_fee_collected, has_urgency, is_revision, color_ids) "
                        + "VALUES (2, 1, 1, 'NOVO', CURRENT_TIMESTAMP, 'Sem pagamento taxa', 50.00, false, false, false, '{1}')");

        // First device has budget_fee = 50.00 and a matching taxa_orcamento payment of 50.00.
        jdbcTemplate.update(
                "UPDATE "
                        + TEST_SCHEMA
                        + ".devices SET budget_fee = 50.00, budget_fee_collected = false WHERE id = 1");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".payments (id, id_device, payment_date, payment_type, payment_value, category) "
                        + "VALUES (2, 1, CURRENT_TIMESTAMP, 'pix', 50.00, 'taxa_orcamento')");

        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();

        Boolean paidDeviceFlag =
                jdbcTemplate.queryForObject(
                        "SELECT budget_fee_collected FROM " + TEST_SCHEMA + ".devices WHERE id = 1",
                        Boolean.class);
        Boolean unpaidDeviceFlag =
                jdbcTemplate.queryForObject(
                        "SELECT budget_fee_collected FROM " + TEST_SCHEMA + ".devices WHERE id = 2",
                        Boolean.class);
        BigDecimal preservedServicePayment =
                jdbcTemplate.queryForObject(
                        "SELECT payment_value FROM " + TEST_SCHEMA + ".payments WHERE id = 1",
                        BigDecimal.class);

        assertThat(paidDeviceFlag).isTrue();
        assertThat(unpaidDeviceFlag).isFalse();
        assertThat(preservedServicePayment).isEqualByComparingTo("150.00");
    }

    @Test
    void shouldExpandDevicesIntoCustomerDevicesWhenMigratingThroughV20WithLegacyData() {
        recreateIsolatedSchema();
        configureFlyway("19").migrate();
        seedBaselineRowsInIsolatedSchema();

        // 2: ENTREGUE with departure date; 3: DESCARTADO without departure, closed in history;
        // 4: ENTREGUE without departure nor history, last_update before 16/06/2026;
        // 5: open with departure date (legacy, decision 6); 6: PRONTO whose revision was reset.
        insertLegacyDevice(
                2, "ENTREGUE", "'2026-07-01 10:00'", "'2026-07-10 15:00'", "'2026-07-10 15:00'");
        insertLegacyDevice(3, "DESCARTADO", "'2026-07-01 10:00'", "NULL", "'2026-08-01 09:00'");
        insertLegacyDevice(4, "ENTREGUE", "'2025-01-01 10:00'", "NULL", "'2025-02-01 09:00'");
        insertLegacyDevice(5, "PRONTO", "'2026-07-01 10:00'", "'2026-07-05 10:00'", "NULL");
        insertLegacyDevice(6, "PRONTO", "'2026-07-01 10:00'", "NULL", "NULL");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".device_history (id_device, field_name, old_value, new_value, history_date) VALUES "
                        + "(3, 'device_status', 'NAO_APROVADO', 'DESCARTADO', '2026-07-20 11:00'),"
                        + "(6, 'revision', 'false', 'true', '2026-07-02 10:00'),"
                        + "(6, 'revision', 'true', 'false', '2026-07-03 10:00')");

        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();

        Integer orphanOrders =
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM "
                                + TEST_SCHEMA
                                + ".devices d LEFT JOIN "
                                + TEST_SCHEMA
                                + ".customer_devices cd ON cd.id = d.id_customer_device"
                                + " WHERE cd.id IS NULL OR cd.id <> d.id"
                                + " OR cd.id_customer <> d.id_customer"
                                + " OR cd.id_brand_model_type <> d.id_brand_model_type"
                                + " OR cd.color_ids <> d.color_ids",
                        Integer.class);
        assertThat(orphanOrders).isZero();

        assertThat(closedAt(2)).isEqualTo("2026-07-10 15:00:00");
        assertThat(closedAt(3)).isEqualTo("2026-07-20 11:00:00");
        assertThat(closedAt(4)).isNull();
        assertThat(closedAt(5)).isNull();
        assertThat(revision(6)).isTrue();
        assertThat(revision(1)).isFalse();
        assertThat(warrantyDays(2)).isEqualTo(90);
        assertThat(warrantyDays(3)).isNull();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT departure_date IS NOT NULL FROM "
                                        + TEST_SCHEMA
                                        + ".devices WHERE id = 5",
                                Boolean.class))
                .isTrue();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(DISTINCT public_token) FROM "
                                        + TEST_SCHEMA
                                        + ".devices",
                                Integer.class))
                .isEqualTo(6);

        // Decision 3 is also enforced by the database: the partial unique index rejects a second
        // open order for the same physical device and ignores the closed ones.
        assertThat(indexDefinition("idx_devices_one_open_order_per_customer_device"))
                .contains("CREATE UNIQUE INDEX", "(id_customer_device)", "WHERE");
        assertThatThrownBy(() -> insertOrderOnCustomerDevice(8, 1, "NOVO"))
                .isInstanceOf(DataIntegrityViolationException.class);
        insertOrderOnCustomerDevice(9, 1, "ENTREGUE");

        // The previous API image inserts orders without id_customer_device: the trigger creates the
        // physical device after the backfilled ids (decision 10).
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".devices (id, id_customer, id_brand_model_type, device_status, entry_date, problem, has_urgency, is_revision, color_ids) "
                        + "VALUES (7, 1, 1, 'NOVO', CURRENT_TIMESTAMP, 'Inserido pela imagem anterior', false, false, '{1}')");
        Integer newCustomerDeviceId =
                jdbcTemplate.queryForObject(
                        "SELECT cd.id FROM "
                                + TEST_SCHEMA
                                + ".devices d JOIN "
                                + TEST_SCHEMA
                                + ".customer_devices cd ON cd.id = d.id_customer_device"
                                + " WHERE d.problem = 'Inserido pela imagem anterior'"
                                + " AND cd.id_customer = 1 AND cd.id_brand_model_type = 1",
                        Integer.class);
        assertThat(newCustomerDeviceId).isEqualTo(7);
    }

    @Test
    void shouldRebackfillClosedAtOfOrdersClosedByThePreviousImageWhenMigratingThroughV21() {
        recreateIsolatedSchema();
        configureFlyway("20").migrate();
        seedBaselineRowsInIsolatedSchema();

        // Closed while the API ran an image older than V20, which leaves closed_at empty.
        // 2: with departure date; 3: without departure, closed in history; 4: already stamped.
        insertLegacyDevice(
                2, "ENTREGUE", "'2026-11-01 10:00'", "'2026-11-27 19:10'", "'2026-11-27 19:10'");
        insertLegacyDevice(3, "DESCARTADO", "'2026-11-01 10:00'", "NULL", "'2026-11-27 19:00'");
        insertLegacyDevice(
                4, "ENTREGUE", "'2026-11-01 10:00'", "'2026-11-20 10:00'", "'2026-11-20 10:00'");
        jdbcTemplate.update(
                "UPDATE "
                        + TEST_SCHEMA
                        + ".devices SET closed_at = NULL WHERE id IN (2, 3);"
                        + " UPDATE "
                        + TEST_SCHEMA
                        + ".devices SET closed_at = '2026-11-20 10:05' WHERE id = 4");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".device_history (id_device, field_name, old_value, new_value, history_date) VALUES "
                        + "(3, 'device_status', 'PRONTO', 'DESCARTADO', '2026-11-27 18:30')");

        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();

        assertThat(closedAt(2)).isEqualTo("2026-11-27 19:10:00");
        assertThat(closedAt(3)).isEqualTo("2026-11-27 18:30:00");
        assertThat(closedAt(4)).isEqualTo("2026-11-20 10:05:00");
        assertThat(closedAt(1)).isNull();
    }

    @Test
    void shouldAcceptNullableGenderAndNormalizeAlphanumericDocumentsWhenMigratingThroughV22() {
        recreateIsolatedSchema();
        configureFlyway("21").migrate();
        seedBaselineRowsInIsolatedSchema();
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customers (id, name, created_at, cpf, gender, email) "
                        + "VALUES (2, 'Cliente CNPJ', CURRENT_TIMESTAMP, '12ABC34501DE35', 'M', 'cnpj@example.com')");

        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();

        assertThat(isNullable("gender")).isTrue();
        assertThat(columnExists("notes")).isTrue();
        assertThat(isNullable("notes")).isTrue();
        assertThat(cpfIndexDefinition()).contains("regexp_replace(upper(", "[^0-9A-Z]");

        jdbcTemplate.update(
                "UPDATE "
                        + TEST_SCHEMA
                        + ".customers SET gender = NULL, notes = 'Só retira à tarde' WHERE id = 2");
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT gender FROM " + TEST_SCHEMA + ".customers WHERE id = 2",
                                String.class))
                .isNull();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT notes FROM " + TEST_SCHEMA + ".customers WHERE id = 2",
                                String.class))
                .isEqualTo("Só retira à tarde");

        // The recreated index ignores the mask and the case, so the same CNPJ cannot be repeated.
        assertThatThrownBy(() ->
                        jdbcTemplate.update(
                                "INSERT INTO "
                                        + TEST_SCHEMA
                                        + ".customers (id, name, created_at, cpf, gender, email) "
                                        + "VALUES (3, 'CNPJ Duplicado', CURRENT_TIMESTAMP, '12.abc.345/01de-35', 'M', 'duplicado@example.com')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldCreateDeviceHistoryStatusIndexWhenMigratingThroughV23() {
        recreateIsolatedSchema();
        configureFlyway("22").migrate();
        seedBaselineRowsInIsolatedSchema();

        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();

        assertThat(indexDefinition("ix_device_history_device_field_date"))
                .contains("CREATE INDEX", "(id_device, field_name, history_date DESC)");
    }

    @Test
    void shouldSeedNotificationTemplatesAndContactMetadataWhenMigratingThroughV24() {
        recreateIsolatedSchema();
        configureFlyway("22").migrate();
        seedBaselineRowsInIsolatedSchema();
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".technicians (id, technician_name, number) VALUES (1, 'Tecnico Migracao', 'T100')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customer_contact (id, id_device, id_technician, phone, type, has_made_contact,"
                        + " last_contact, conversation, device_status) VALUES"
                        + " (1, 1, 1, '44999990001', 'ligacao', false,"
                        + " TIMESTAMP '2026-11-01 10:00:00', 'Contato legado', 'NOVO')");

        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();

        assertThat(columnExists("notification_templates", "body")).isTrue();
        assertThat(columnExists("customer_contact", "phone_id")).isTrue();
        assertThat(columnExists("customer_contact", "automated")).isTrue();
        assertThat(columnExists("customer_contact", "delivery_status")).isTrue();

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM " + TEST_SCHEMA + ".notification_templates",
                                Integer.class))
                .isEqualTo(2);
        assertThat(templateBody("SERVICE_ORDER_CREATED"))
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_CREATED.defaultBody());
        assertThat(templateBody("SERVICE_ORDER_READY"))
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_READY.defaultBody());
        // Automations start disabled: the user opts in before any message is sent.
        assertThat(templateEnabled("SERVICE_ORDER_CREATED")).isFalse();
        assertThat(templateEnabled("SERVICE_ORDER_READY")).isFalse();
        assertThat(columnDefault("notification_templates", "enabled")).isEqualTo("false");

        Map<String, Object> legacyContact =
                jdbcTemplate.queryForMap(
                        "SELECT phone_id, automated, delivery_status FROM "
                                + TEST_SCHEMA
                                + ".customer_contact WHERE id = 1");
        assertThat(legacyContact.get("phone_id")).isNull();
        assertThat(legacyContact.get("automated")).isEqualTo(false);
        assertThat(legacyContact.get("delivery_status")).isEqualTo("MANUAL");

        // The optional link keeps referential integrity and survives the phone deletion.
        jdbcTemplate.update(
                "UPDATE " + TEST_SCHEMA + ".customer_contact SET phone_id = 1 WHERE id = 1");
        jdbcTemplate.update("DELETE FROM " + TEST_SCHEMA + ".phones WHERE id = 1");
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT phone_id FROM "
                                        + TEST_SCHEMA
                                        + ".customer_contact WHERE id = 1",
                                Integer.class))
                .isNull();
    }

    @Test
    void shouldRenameOrdersPreservingDataWhenMigratingFromV25ToV26() {
        recreateIsolatedSchema();
        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();
        seedCatalogRowsInIsolatedSchema();
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customer_devices (id, id_customer, id_brand_model_type, color_ids)"
                        + " VALUES (10, 1, 1, '{1}'), (11, 1, 1, '{1}'), (12, 1, 1, '{1}')");
        // Ids come from the identity sequence, as in production: open, closed and a legacy open
        // order with a departure date, which WORKS-51 keeps as is.
        int openId = insertV25Order(10, "EM_ANDAMENTO", "'2026-11-01 10:00'", "NULL", "NULL");
        int closedId =
                insertV25Order(
                        11,
                        "ENTREGUE",
                        "'2026-10-01 10:00'",
                        "'2026-10-05 10:00'",
                        "'2026-10-05 10:00'");
        int openWithDepartureId =
                insertV25Order(12, "PRONTO", "'2026-09-01 10:00'", "'2026-09-03 10:00'", "NULL");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".device_history (id_device, field_name, old_value, new_value) VALUES"
                        + " (?, 'device_status', '', 'NOVO'),"
                        + " (?, 'device_status', 'PRONTO', 'ENTREGUE'),"
                        + " (?, 'device_status', 'EM_ANDAMENTO', 'PRONTO')",
                openId,
                closedId,
                openWithDepartureId);
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".payments (id_device, payment_date, payment_type, payment_value,"
                        + " category) VALUES (?, CURRENT_TIMESTAMP, 'pix', 150.00, 'servicos'),"
                        + " (?, CURRENT_TIMESTAMP, 'pix', 30.00, 'taxa_orcamento')",
                closedId,
                openWithDepartureId);
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customer_contact (id_device, phone, type, last_contact, device_status)"
                        + " VALUES (?, '44999990001', 'ligacao', TIMESTAMP '2026-11-02 10:00',"
                        + " 'EM_ANDAMENTO'), (?, '44999990001', 'whatsapp',"
                        + " TIMESTAMP '2026-09-03 11:00', 'PRONTO')",
                openId,
                openWithDepartureId);

        List<Integer> orderIdsBefore = ids("devices");
        List<Integer> historyIdsBefore = ids("device_history");
        List<Integer> paymentIdsBefore = ids("payments");
        List<Integer> contactIdsBefore = ids("customer_contact");
        String historyBefore = rowsOf("device_history", "id_device");
        String paymentsBefore = rowsOf("payments", "id_device");
        String contactsBefore = rowsOf("customer_contact", "id_device");
        String openWithDepartureBefore = orderSnapshot("devices", openWithDepartureId);
        long sequenceBefore = sequenceLastValue("devices_id_seq");

        MigrateResult result = configureFlyway("26").migrate();
        assertThat(result.targetSchemaVersion).isEqualTo("26");

        assertThat(ids("service_orders")).isEqualTo(orderIdsBefore).hasSize(3);
        assertThat(ids("service_order_history")).isEqualTo(historyIdsBefore).hasSize(3);
        assertThat(ids("payments")).isEqualTo(paymentIdsBefore).hasSize(2);
        assertThat(ids("customer_contact")).isEqualTo(contactIdsBefore).hasSize(2);
        assertThat(rowsOf("service_order_history", "id_service_order")).isEqualTo(historyBefore);
        assertThat(rowsOf("payments", "id_service_order")).isEqualTo(paymentsBefore);
        assertThat(rowsOf("customer_contact", "id_service_order")).isEqualTo(contactsBefore);
        assertThat(orderSnapshot("service_orders", openWithDepartureId))
                .isEqualTo(openWithDepartureBefore)
                .contains(
                        "\"departure_date\": \"2026-09-03T10:00:00\"",
                        "\"device_status\": \"PRONTO\"");

        // The identity sequence is renamed, still bound to the column and continues from its value.
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT pg_get_serial_sequence(?, 'id')",
                                String.class,
                                TEST_SCHEMA + ".service_orders"))
                .isEqualTo(TEST_SCHEMA + ".service_orders_id_seq");
        assertThat(sequenceLastValue("service_orders_id_seq")).isEqualTo(sequenceBefore);
        Integer maxOrderId =
                jdbcTemplate.queryForObject(
                        "SELECT MAX(id) FROM " + TEST_SCHEMA + ".service_orders", Integer.class);
        Long nextOrderId =
                jdbcTemplate.queryForObject(
                        "SELECT nextval('" + TEST_SCHEMA + ".service_orders_id_seq')", Long.class);
        assertThat(nextOrderId).isGreaterThan(maxOrderId.longValue());

        // Every foreign key to the orders survives the rename, validated, on the renamed table.
        String so = TEST_SCHEMA + ".service_orders";
        assertThat(
                        jdbcTemplate.queryForList(
                                "SELECT n.nspname || '.' || c.relname || '.' || k.conname"
                                        + " FROM pg_constraint k"
                                        + " JOIN pg_class c ON c.oid = k.conrelid"
                                        + " JOIN pg_namespace n ON n.oid = c.relnamespace"
                                        + " WHERE k.contype = 'f' AND k.convalidated"
                                        + " AND k.confrelid = ?::regclass ORDER BY 1",
                                String.class,
                                so))
                .containsExactly(
                        TEST_SCHEMA + ".customer_contact.fk_customer_contact_service_orders",
                        TEST_SCHEMA + ".payments.fk_payments_service_orders",
                        TEST_SCHEMA
                                + ".service_order_accessories"
                                + ".fk_service_order_accessories_service_orders",
                        TEST_SCHEMA
                                + ".service_order_history.fk_service_order_history_service_orders",
                        TEST_SCHEMA + ".service_orders.fk_service_orders_origin_order");
        assertThatThrownBy(() ->
                        jdbcTemplate.update(
                                "INSERT INTO "
                                        + TEST_SCHEMA
                                        + ".payments (id_service_order, payment_date, payment_type,"
                                        + " payment_value, category) VALUES (999999,"
                                        + " CURRENT_TIMESTAMP, 'pix', 1.00, 'servicos')"))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Without the V20 trigger an order must name its physical device.
        assertThatThrownBy(() ->
                        jdbcTemplate.update(
                                "INSERT INTO "
                                        + TEST_SCHEMA
                                        + ".service_orders (device_status, entry_date, problem,"
                                        + " has_urgency, is_revision) VALUES ('NOVO',"
                                        + " CURRENT_TIMESTAMP, 'Sem aparelho', false, false)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(legacyNamedObjects(TEST_SCHEMA)).isEmpty();
    }

    @Test
    void shouldAbortV26_whenALegacyOrderColumnDivergesFromItsPhysicalDevice() {
        recreateIsolatedSchema();
        configureFlyway(LAST_VERSION_BEFORE_CONTRACTION).migrate();
        seedCatalogRowsInIsolatedSchema();
        jdbcTemplate.update(
                "INSERT INTO " + TEST_SCHEMA + ".colors (id, color) VALUES (2, 'azul')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customer_devices (id, id_customer, id_brand_model_type, color_ids)"
                        + " VALUES (10, 1, 1, '{2}')");
        // The order still carries the old color: dropping color_ids would lose the only copy.
        int orderId = insertV25Order(10, "EM_ANDAMENTO", "'2026-11-01 10:00'", "NULL", "NULL");

        assertThatThrownBy(() -> configureFlyway(MigrationVersion.LATEST.getVersion()).migrate())
                .hasMessageContaining("V26 abortada: 1 OS");

        assertThat(ids("devices")).containsExactly(orderId);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT color_ids::text FROM "
                                        + TEST_SCHEMA
                                        + ".devices WHERE id = ?",
                                String.class,
                                orderId))
                .isEqualTo("{1}");
    }

    @Test
    void shouldLeaveNoLegacyOrderNamesInTheApplicationSchemaAfterV26() {
        assertThat(legacyNamedObjects("public")).isEmpty();
    }

    /**
     * Tables, columns, indexes, sequences, constraints, triggers and functions of {@code schema}
     * still named after the pre-V26 order model. {@code customer_devices} (the physical device) is
     * a current name and is stripped before matching.
     */
    private List<String> legacyNamedObjects(String schema) {
        return jdbcTemplate.queryForList(
                "SELECT kind || ' ' || name FROM ("
                        + " SELECT 'relation:' || c.relkind::text AS kind, c.relname::text AS name"
                        + "   FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace"
                        + "  WHERE n.nspname = ?"
                        + " UNION ALL SELECT 'column', table_name || '.' || column_name"
                        + "   FROM information_schema.columns WHERE table_schema = ?"
                        + " UNION ALL SELECT 'constraint', conname::text FROM pg_constraint"
                        + "  WHERE connamespace = ?::regnamespace"
                        + " UNION ALL SELECT 'trigger', t.tgname::text FROM pg_trigger t"
                        + "   JOIN pg_class c ON c.oid = t.tgrelid"
                        + "   JOIN pg_namespace n ON n.oid = c.relnamespace"
                        + "  WHERE n.nspname = ? AND NOT t.tgisinternal"
                        + " UNION ALL SELECT 'function', proname::text FROM pg_proc"
                        + "  WHERE pronamespace = ?::regnamespace"
                        + ") objects"
                        + " WHERE regexp_replace(name, 'customer_devices', '', 'g')"
                        + " ~ '(^|_|\\.)(devices|device_history|id_device|devices_fill_customer_device)(_|$)'"
                        + " ORDER BY 1",
                String.class,
                schema,
                schema,
                schema,
                schema,
                schema);
    }

    private int insertV25Order(
            int customerDeviceId,
            String status,
            String entryDate,
            String departureDate,
            String closedAt) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".devices (id_customer, id_brand_model_type, color_ids, id_customer_device,"
                        + " device_status, entry_date, departure_date, closed_at, problem,"
                        + " has_urgency, is_revision) VALUES (1, 1, '{1}', ?, ?, "
                        + entryDate
                        + ", "
                        + departureDate
                        + ", "
                        + closedAt
                        + ", 'Contracao', false, false) RETURNING id",
                Integer.class,
                customerDeviceId,
                status);
    }

    private List<Integer> ids(String table) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM " + TEST_SCHEMA + "." + table + " ORDER BY id", Integer.class);
    }

    /** Rows of {@code table} as JSON, with the order reference column under a stable key. */
    private String rowsOf(String table, String orderColumn) {
        return jdbcTemplate.queryForObject(
                "SELECT jsonb_agg((to_jsonb(t) - ?) || jsonb_build_object('order_ref', "
                        + orderColumn
                        + ") ORDER BY id)::text FROM "
                        + TEST_SCHEMA
                        + "."
                        + table
                        + " t",
                String.class,
                orderColumn);
    }

    /** The order row without the columns V26 drops. */
    private String orderSnapshot(String table, int id) {
        return jdbcTemplate.queryForObject(
                "SELECT (to_jsonb(t) - 'id_customer' - 'id_brand_model_type' - 'color_ids')::text"
                        + " FROM "
                        + TEST_SCHEMA
                        + "."
                        + table
                        + " t WHERE id = ?",
                String.class,
                id);
    }

    private long sequenceLastValue(String sequence) {
        return jdbcTemplate.queryForObject(
                "SELECT last_value FROM " + TEST_SCHEMA + "." + sequence, Long.class);
    }

    private String templateBody(String key) {
        return jdbcTemplate.queryForObject(
                "SELECT body FROM " + TEST_SCHEMA + ".notification_templates WHERE \"key\" = ?",
                String.class,
                key);
    }

    private boolean templateEnabled(String key) {
        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        "SELECT enabled FROM "
                                + TEST_SCHEMA
                                + ".notification_templates WHERE \"key\" = ?",
                        Boolean.class,
                        key));
    }

    private String columnDefault(String tableName, String columnName) {
        return jdbcTemplate.queryForObject(
                "SELECT column_default FROM information_schema.columns"
                        + " WHERE table_schema = ? AND table_name = ? AND column_name = ?",
                String.class,
                TEST_SCHEMA,
                tableName,
                columnName);
    }

    private boolean isNullable(String columnName) {
        return "YES"
                .equals(
                        jdbcTemplate.queryForObject(
                                "SELECT is_nullable FROM information_schema.columns"
                                        + " WHERE table_schema = ? AND table_name = 'customers'"
                                        + " AND column_name = ?",
                                String.class,
                                TEST_SCHEMA,
                                columnName));
    }

    private boolean columnExists(String columnName) {
        return columnExists("customers", columnName);
    }

    private boolean columnExists(String tableName, String columnName) {
        Integer count =
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM information_schema.columns"
                                + " WHERE table_schema = ? AND table_name = ? AND column_name = ?",
                        Integer.class,
                        TEST_SCHEMA,
                        tableName,
                        columnName);
        return count != null && count > 0;
    }

    private String cpfIndexDefinition() {
        return jdbcTemplate.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname ="
                        + " 'idx_customers_cpf_unique'",
                String.class,
                TEST_SCHEMA);
    }

    private String indexDefinition(String indexName) {
        return jdbcTemplate.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname = ?",
                String.class,
                TEST_SCHEMA,
                indexName);
    }

    private void insertOrderOnCustomerDevice(int id, int customerDeviceId, String status) {
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".devices (id, id_customer, id_customer_device, id_brand_model_type,"
                        + " device_status, entry_date, problem, has_urgency, is_revision, color_ids)"
                        + " VALUES (?, 1, ?, 1, ?, CURRENT_TIMESTAMP, 'Ordem do indice', false,"
                        + " false, '{1}')",
                id,
                customerDeviceId,
                status);
    }

    private void insertLegacyDevice(
            int id, String status, String entryDate, String departureDate, String lastUpdate) {
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".devices (id, id_customer, id_brand_model_type, device_status, entry_date, departure_date, last_update, problem, has_urgency, is_revision, color_ids) "
                        + "VALUES ("
                        + id
                        + ", 1, 1, '"
                        + status
                        + "', "
                        + entryDate
                        + ", "
                        + departureDate
                        + ", "
                        + lastUpdate
                        + ", 'Legado', false, false, '{1}')");
    }

    private String closedAt(int deviceId) {
        return jdbcTemplate.queryForObject(
                "SELECT to_char(closed_at, 'YYYY-MM-DD HH24:MI:SS') FROM "
                        + TEST_SCHEMA
                        + ".devices WHERE id = ?",
                String.class,
                deviceId);
    }

    private Boolean revision(int deviceId) {
        return jdbcTemplate.queryForObject(
                "SELECT is_revision FROM " + TEST_SCHEMA + ".devices WHERE id = ?",
                Boolean.class,
                deviceId);
    }

    private Integer warrantyDays(int deviceId) {
        return jdbcTemplate.queryForObject(
                "SELECT warranty_days FROM " + TEST_SCHEMA + ".devices WHERE id = ?",
                Integer.class,
                deviceId);
    }

    private void recreateIsolatedSchema() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + TEST_SCHEMA + " CASCADE");
        jdbcTemplate.execute("CREATE SCHEMA " + TEST_SCHEMA);
    }

    private Flyway configureFlyway(String target) {
        var config =
                Flyway.configure()
                        .dataSource(dataSource)
                        .locations(MIGRATIONS_LOCATION)
                        .schemas(TEST_SCHEMA)
                        .defaultSchema(TEST_SCHEMA)
                        .initSql("SET search_path TO " + TEST_SCHEMA + ", public");
        if (target != null) {
            config.target(target);
        }
        return config.load();
    }

    private void seedBaselineRowsInIsolatedSchema() {
        seedCatalogRowsInIsolatedSchema();
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".devices (id, id_customer, id_brand_model_type, device_status, entry_date, problem, budget_fee, budget_fee_collected, has_urgency, is_revision, color_ids) "
                        + "VALUES (1, 1, 1, 'NOVO', CURRENT_TIMESTAMP, 'Tela trincada', 0.00, false, false, false, '{1}')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".payments (id, id_device, payment_date, payment_type, payment_value, category) "
                        + "VALUES (1, 1, CURRENT_TIMESTAMP, 'pix', 150.00, 'servicos')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".api_keys (id, key_value, client_name, user_identifier, platform, role, description, active, created_at) "
                        + "VALUES (1, 'hash_legacy_key', 'legacy_client', 'legacy_user', 'MOBILE', 'ADMIN', 'Legacy key', true, CURRENT_TIMESTAMP)");
    }

    /** Baseline rows on the post-contraction schema (V26+): service order, payment, history. */
    private void seedPostContractionRowsInIsolatedSchema() {
        seedCatalogRowsInIsolatedSchema();
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customer_devices (id, id_customer, id_brand_model_type, color_ids)"
                        + " VALUES (1, 1, 1, '{1}')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".service_orders (id, id_customer_device, device_status, entry_date,"
                        + " problem, budget_fee, budget_fee_collected, has_urgency, is_revision)"
                        + " OVERRIDING SYSTEM VALUE"
                        + " VALUES (1, 1, 'NOVO', CURRENT_TIMESTAMP, 'Tela trincada', 0.00, false,"
                        + " false, false)");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".payments (id, id_service_order, payment_date, payment_type,"
                        + " payment_value, category)"
                        + " VALUES (1, 1, CURRENT_TIMESTAMP, 'pix', 150.00, 'servicos')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".service_order_history (id_service_order, field_name, old_value,"
                        + " new_value) VALUES (1, 'device_status', '', 'NOVO')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".api_keys (id, key_value, client_name, user_identifier, platform, role, description, active, created_at) "
                        + "VALUES (1, 'hash_legacy_key', 'legacy_client', 'legacy_user', 'MOBILE', 'ADMIN', 'Legacy key', true, CURRENT_TIMESTAMP)");
    }

    /** Customer, phone and catalog rows shared by the seeds; no order rows. */
    private void seedCatalogRowsInIsolatedSchema() {
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customers (id, name, created_at, cpf, gender, email) "
                        + "VALUES (1, 'Cliente Migracao', CURRENT_TIMESTAMP, '31781477051', 'M', 'migracao@example.com')");
        jdbcTemplate.update(
                "INSERT INTO " + TEST_SCHEMA + ".phones (id, number) VALUES (1, '44999990001')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".customer_phones (id_customer, id_phone, is_main, alias) "
                        + "VALUES (1, 1, true, 'Principal')");
        jdbcTemplate.update(
                "INSERT INTO " + TEST_SCHEMA + ".brands (id, brand) VALUES (1, 'Samsung')");
        jdbcTemplate.update(
                "INSERT INTO " + TEST_SCHEMA + ".models (id, model) VALUES (1, 'Galaxy S24')");
        jdbcTemplate.update(
                "INSERT INTO " + TEST_SCHEMA + ".types (id, type) VALUES (1, 'Celular')");
        jdbcTemplate.update(
                "INSERT INTO "
                        + TEST_SCHEMA
                        + ".brands_models_types (id, id_brand, id_model, id_type) VALUES (1, 1, 1, 1)");
        jdbcTemplate.update(
                "INSERT INTO " + TEST_SCHEMA + ".colors (id, color) VALUES (1, 'preto')");
    }
}

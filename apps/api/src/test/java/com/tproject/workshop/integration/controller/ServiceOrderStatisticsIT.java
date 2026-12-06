package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/**
 * {@code GET /v1/service-orders/statistics}: per-status counters, the recently viewed orders and
 * the operational alerts (WORKS-11) — ready awaiting pickup, orders without contact and the repair
 * cycle discounting AGUARDANDO.
 */
class ServiceOrderStatisticsIT extends AbstractIntegrationTest {

    private static final String ORDER_PATH = "/v1/service-orders";
    private static final String PATH = ORDER_PATH + "/statistics";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int customerId;
    private int technicianId;
    private int phoneType;
    private int notebookType;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        customerId = fixtures.customer("Alerta Cliente");
        technicianId = fixtures.technician("Alerta Tecnico", "T100");
        phoneType = fixtures.brandModelType("Samsung", "Galaxy", "Celular");
        notebookType = fixtures.brandModelType("Dell", "Inspiron", "Notebook");
    }

    @Test
    @DisplayName("Returns zeroed alerts, null cycle and default thresholds without orders")
    void shouldReturnZeroedAlerts_whenThereAreNoOrders() {
        JsonPath body = statistics();

        assertThat(body.getLong("operationalAlerts.readyAwaitingPickupCount")).isZero();
        assertThat(body.getLong("operationalAlerts.withoutContactCount")).isZero();
        assertThat(body.getLong("operationalAlerts.withoutContactWaitingCount")).isZero();
        assertThat(body.getLong("operationalAlerts.withoutContactNotApprovedCount")).isZero();
        assertThat((Object) body.get("operationalAlerts.averageRepairDays")).isNull();
        assertThat(body.getList("operationalAlerts.averageRepairDaysByDeviceType")).isEmpty();
        assertThat(body.getInt("operationalAlerts.thresholds.readyDays")).isEqualTo(7);
        assertThat(body.getInt("operationalAlerts.thresholds.noContactDays")).isEqualTo(5);
        assertThat(body.getInt("operationalAlerts.thresholds.discardNoticeDays")).isEqualTo(180);
    }

    @Test
    @DisplayName("Counts ready orders without pickup beyond the threshold, including legacy rows")
    void shouldCountReadyAwaitingPickup_whenProntoWithoutDepartureBeyondThreshold() {
        int oldReady = order("PRONTO", 20);
        statusHistory(oldReady, "APROVADO", "PRONTO", 10);

        int recentReady = order("PRONTO", 9);
        statusHistory(recentReady, "APROVADO", "PRONTO", 5);

        int pickedUp = order("PRONTO", 20);
        statusHistory(pickedUp, "APROVADO", "PRONTO", 10);
        jdbcTemplate.update(
                "UPDATE service_orders SET departure_date = CURRENT_TIMESTAMP - INTERVAL '1 day'"
                        + " WHERE id = ?",
                pickedUp);

        // Legacy order without a PRONTO transition: the fallback is last_update/created_at.
        int legacyReady = order("PRONTO", 30);
        jdbcTemplate.update(
                "UPDATE service_orders SET last_update = CURRENT_TIMESTAMP - INTERVAL '8 days'"
                        + " WHERE id = ?",
                legacyReady);

        assertThat(statistics().getLong("operationalAlerts.readyAwaitingPickupCount")).isEqualTo(2);
    }

    @Test
    @DisplayName("Splits stale orders without contact by AGUARDANDO and NAO_APROVADO")
    void shouldSplitWithoutContact_whenWaitingOrNotApprovedAreStale() {
        order("AGUARDANDO", 10);
        order("NAO_APROVADO", 8);
        int waitingWithRecentContact = order("AGUARDANDO", 10);
        contact(waitingWithRecentContact, "AGUARDANDO", 1);
        int notApprovedWithOldContact = order("NAO_APROVADO", 10);
        contact(notApprovedWithOldContact, "NAO_APROVADO", 6);
        order("AGUARDANDO", 2);

        JsonPath body = statistics();

        assertThat(body.getLong("operationalAlerts.withoutContactCount")).isEqualTo(3);
        assertThat(body.getLong("operationalAlerts.withoutContactWaitingCount")).isEqualTo(1);
        assertThat(body.getLong("operationalAlerts.withoutContactNotApprovedCount")).isEqualTo(2);
    }

    @Test
    @DisplayName("A FAILED attempt alone does not count as contact for the without-contact alert")
    void shouldKeepWithoutContact_whenTheOnlyAttemptFailed() {
        int waiting = order("AGUARDANDO", 10);
        contact(waiting, "AGUARDANDO", 1, "FAILED");
        int notApproved = order("NAO_APROVADO", 10);
        contact(notApproved, "NAO_APROVADO", 1, "FAILED");

        JsonPath body = statistics();

        assertThat(body.getLong("operationalAlerts.withoutContactCount")).isEqualTo(2);
        assertThat(body.getLong("operationalAlerts.withoutContactWaitingCount")).isEqualTo(1);
        assertThat(body.getLong("operationalAlerts.withoutContactNotApprovedCount")).isEqualTo(1);
    }

    @Test
    @DisplayName("Averages the repair cycle discounting AGUARDANDO in the last 90 days")
    void shouldAverageRepairCycleDiscountingWaitingTime() {
        // 10 days from entry to PRONTO, 2 of them in AGUARDANDO -> 8 days.
        int withWaiting = order(phoneType, "PRONTO", 20);
        statusHistory(withWaiting, "", "NOVO", 20);
        statusHistory(withWaiting, "NOVO", "AGUARDANDO", 16);
        statusHistory(withWaiting, "AGUARDANDO", "APROVADO", 14);
        statusHistory(withWaiting, "APROVADO", "PRONTO", 10);

        // 3 days from entry to PRONTO, no waiting.
        int withoutWaiting = order(notebookType, "PRONTO", 8);
        statusHistory(withoutWaiting, "", "NOVO", 8);
        statusHistory(withoutWaiting, "NOVO", "EM_ANDAMENTO", 7);
        statusHistory(withoutWaiting, "EM_ANDAMENTO", "PRONTO", 5);

        // Legacy order without a PRONTO transition: the fallback is last_update/created_at.
        int legacyReady = order(notebookType, "PRONTO", 12);
        jdbcTemplate.update(
                "UPDATE service_orders SET last_update = CURRENT_TIMESTAMP - INTERVAL '6 days'"
                        + " WHERE id = ?",
                legacyReady);

        // Ready 100 days ago: outside the 90-day window, so it does not skew the average.
        int outsideWindow = order(phoneType, "PRONTO", 120);
        statusHistory(outsideWindow, "", "NOVO", 120);
        statusHistory(outsideWindow, "APROVADO", "PRONTO", 100);

        JsonPath body = statistics();

        assertThat(body.getDouble("operationalAlerts.averageRepairDays")).isEqualTo(5.7);
        assertThat(
                        body.getList(
                                "operationalAlerts.averageRepairDaysByDeviceType.deviceTypeName",
                                String.class))
                .containsExactly("notebook", "celular");
        assertThat(
                        body.getList(
                                "operationalAlerts.averageRepairDaysByDeviceType.averageDays",
                                Double.class))
                .containsExactly(4.5, 8.0);
        assertThat(
                        body.getList(
                                "operationalAlerts.averageRepairDaysByDeviceType.sampleCount",
                                Integer.class))
                .containsExactly(2, 1);
    }

    @Test
    @DisplayName("Returns zeroed status counters without orders")
    void shouldReturnZeroedCounters_whenThereAreNoOrders() {
        JsonPath body = statistics();

        for (String status :
                new String[] {
                    "NOVO",
                    "EM_ANDAMENTO",
                    "AGUARDANDO",
                    "ENTREGUE",
                    "PRONTO",
                    "DESCARTADO",
                    "REVISAO",
                    "URGENTE",
                    "APROVADO",
                    "NAO_APROVADO"
                }) {
            assertThat(body.getInt(status + ".total")).as(status).isZero();
            assertThat(body.getInt(status + ".lastMonth")).as(status).isZero();
        }
        assertThat(body.getList("last_viewed_devices")).isEmpty();
    }

    @Test
    @DisplayName("Counts orders per status, and urgency and revision only for open orders")
    void shouldCountOrdersPerStatus_whenOrdersExist() {
        order("EM_ANDAMENTO", 1);
        int urgent = order("EM_ANDAMENTO", 1);
        order("AGUARDANDO", 1);
        order("NOVO", 1);
        int revision = order("NOVO", 1);
        int closedRevision = order("ENTREGUE", 1);
        int closedUrgent = order("DESCARTADO", 1);
        jdbcTemplate.update("UPDATE service_orders SET has_urgency = true WHERE id = ?", urgent);
        jdbcTemplate.update("UPDATE service_orders SET is_revision = true WHERE id = ?", revision);
        // Closed orders keep is_revision (decision 7) but are not counted as revision/urgent.
        jdbcTemplate.update(
                "UPDATE service_orders SET is_revision = true WHERE id = ?", closedRevision);
        jdbcTemplate.update(
                "UPDATE service_orders SET has_urgency = true WHERE id = ?", closedUrgent);

        JsonPath body = statistics();

        assertThat(body.getInt("EM_ANDAMENTO.total")).isEqualTo(2);
        assertThat(body.getInt("AGUARDANDO.total")).isEqualTo(1);
        assertThat(body.getInt("NOVO.total")).isEqualTo(2);
        assertThat(body.getInt("ENTREGUE.total")).isEqualTo(1);
        assertThat(body.getInt("DESCARTADO.total")).isEqualTo(1);
        assertThat(body.getInt("PRONTO.total")).isZero();
        assertThat(body.getInt("URGENTE.total")).isEqualTo(1);
        assertThat(body.getInt("REVISAO.total")).isEqualTo(1);
    }

    @Test
    @DisplayName("Viewing an order feeds last_viewed_devices through the view event")
    void shouldListLastViewedOrders_whenOrdersWereViewedThroughTheApi() {
        int viewed = order("NOVO", 1);

        given().spec(getAuthenticatedSpec())
                .get(ORDER_PATH + "/" + viewed)
                .then()
                .statusCode(HttpStatus.OK.value());

        // The listener runs after the commit and on another thread; poll until it lands.
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() ->
                        assertThat(
                                        statistics()
                                                .getList(
                                                        "last_viewed_devices.deviceId",
                                                        Integer.class))
                                .containsExactly(viewed));
    }

    @Test
    @DisplayName("The most recently viewed order comes first")
    void shouldOrderLastViewedDevices_whenTwoOrdersWereViewed() {
        int older = order("NOVO", 1);
        int newer = order("NOVO", 1);
        jdbcTemplate.update(
                "UPDATE service_orders SET last_viewed_at = now() - interval '2 hours' WHERE id = ?",
                older);
        jdbcTemplate.update("UPDATE service_orders SET last_viewed_at = now() WHERE id = ?", newer);

        JsonPath body = statistics();

        assertThat(body.getList("last_viewed_devices")).hasSize(2);
        assertThat(body.getList("last_viewed_devices.deviceId", Integer.class))
                .containsExactly(newer, older);
    }

    private JsonPath statistics() {
        return given().spec(getAuthenticatedSpec())
                .get(PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }

    private int order(String status, int entryDaysAgo) {
        return order(phoneType, status, entryDaysAgo);
    }

    private int order(int brandModelTypeId, String status, int entryDaysAgo) {
        int id = fixtures.device(customerId, brandModelTypeId, technicianId, status);
        jdbcTemplate.update(
                "UPDATE service_orders SET entry_date = CURRENT_TIMESTAMP - make_interval(days => ?)"
                        + " WHERE id = ?",
                entryDaysAgo,
                id);
        return id;
    }

    private void statusHistory(int orderId, String oldStatus, String newStatus, int daysAgo) {
        jdbcTemplate.update(
                "INSERT INTO service_order_history (id_service_order, field_name, old_value, new_value,"
                        + " history_date) VALUES (?, 'device_status', ?, ?,"
                        + " CURRENT_TIMESTAMP - make_interval(days => ?))",
                orderId,
                oldStatus,
                newStatus,
                daysAgo);
    }

    private void contact(int orderId, String status, int daysAgo) {
        contact(orderId, status, daysAgo, "MANUAL");
    }

    private void contact(int orderId, String status, int daysAgo, String deliveryStatus) {
        jdbcTemplate.update(
                "INSERT INTO customer_contact (id_service_order, id_technician, phone, type,"
                        + " has_made_contact, last_contact, conversation, device_status, automated,"
                        + " delivery_status)"
                        + " VALUES (?, ?, '9876543210', 'ligacao', ?,"
                        + " CURRENT_TIMESTAMP - make_interval(days => ?), 'Contato', ?, ?, ?)",
                orderId,
                technicianId,
                "SENT".equals(deliveryStatus),
                daysAgo,
                status,
                !"MANUAL".equals(deliveryStatus),
                deliveryStatus);
    }
}

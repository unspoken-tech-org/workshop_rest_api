package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.RecordingWhatsAppNotificationProvider;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/** Automatic WhatsApp notifications of service orders (8.5) with a stub provider. */
class ServiceOrderNotificationIT extends AbstractIntegrationTest {

    private static final String PATH = "/v1/service-orders";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired private ApplicationContext context;
    @Autowired private RecordingWhatsAppNotificationProvider provider;

    private IntegrationFixtures fixtures;
    private int customerId;
    private int technicianId;
    private int brandModelTypeId;
    private String mainPhone;
    private int mainPhoneId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        customerId = fixtures.customer("Notifica Cliente");
        mainPhone = uniquePhone();
        mainPhoneId = fixtures.customerPhone(customerId, mainPhone, true, "Celular");
        technicianId = fixtures.technician("Notifica Tecnico", "T077");
        brandModelTypeId = fixtures.anyBrandModelType();
        fixtures.type("Ventilador");
        fixtures.brand("Mondial");
        fixtures.model("V40");
        fixtures.notificationTemplate(
                "SERVICE_ORDER_CREATED", "Olá {cliente}, recebemos a OS #{os}.", true);
        fixtures.notificationTemplate(
                "SERVICE_ORDER_READY", "Olá {cliente}, a OS #{os} está pronta.", true);
    }

    @Test
    void shouldSendCreatedNotificationAndRecordSentContact_whenOpeningWithNotify() {
        Map<String, Object> body = newOrderBody();
        body.put("notifyCustomer", true);

        int orderId = post(body).getInt("id");

        List<Map<String, Object>> contacts = awaitContacts(orderId, 1);
        assertThat(provider.sentTo(mainPhone))
                .containsExactly(
                        new RecordingWhatsAppNotificationProvider.SentMessage(
                                mainPhone,
                                "Olá Notifica Cliente, recebemos a OS #" + orderId + "."));
        Map<String, Object> contact = contacts.get(0);
        assertThat(contact)
                .containsEntry("automated", true)
                .containsEntry("delivery_status", "SENT")
                .containsEntry("type", "mensagem")
                .containsEntry("phone", mainPhone)
                .containsEntry("phone_id", mainPhoneId)
                .containsEntry("id_technician", technicianId);
        JsonPath detail = get(orderId);
        assertThat(detail.getString("customerContacts[0].deliveryStatus")).isEqualTo("SENT");
        assertThat(detail.getBoolean("customerContacts[0].automated")).isTrue();
    }

    @Test
    void shouldSendCreatedNotificationAndRecordOwnerlessContact_whenOrderHasNoTechnician() {
        Map<String, Object> body = newOrderBody();
        body.remove("technicianId");
        body.put("notifyCustomer", true);

        int orderId = post(body).getInt("id");

        List<Map<String, Object>> contacts = awaitContacts(orderId, 1);
        assertThat(provider.sentTo(mainPhone))
                .containsExactly(
                        new RecordingWhatsAppNotificationProvider.SentMessage(
                                mainPhone,
                                "Olá Notifica Cliente, recebemos a OS #" + orderId + "."));
        Map<String, Object> contact = contacts.get(0);
        assertThat(contact)
                .containsEntry("automated", true)
                .containsEntry("delivery_status", "SENT")
                .containsEntry("type", "mensagem")
                .containsEntry("phone", mainPhone)
                .containsEntry("phone_id", mainPhoneId);
        assertThat(contact.get("id_technician")).isNull();
        JsonPath detail = get(orderId);
        assertThat(detail.getBoolean("customerContacts[0].automated")).isTrue();
        assertThat((Object) detail.get("customerContacts[0].technicianId")).isNull();
        assertThat((Object) detail.get("customerContacts[0].technicianName")).isNull();
    }

    @Test
    void shouldNotNotify_whenNotifyCustomerIsAbsent() throws InterruptedException {
        int orderId = post(newOrderBody()).getInt("id");

        Thread.sleep(500);
        assertThat(contactsOf(orderId)).isEmpty();
        assertThat(provider.sentTo(mainPhone)).isEmpty();
    }

    @Test
    void shouldSendCustomMessageToRequestedPhone_whenOrderBecomesReady() {
        String otherPhone = uniquePhone();
        int otherPhoneId = fixtures.customerPhone(customerId, otherPhone, false, "Trabalho");
        int orderId = order("EM_ANDAMENTO");

        JsonPath order =
                patchStatus(
                        orderId,
                        Map.of(
                                "status",
                                "PRONTO",
                                "notifyCustomer",
                                true,
                                "notifyPhoneId",
                                otherPhoneId,
                                "customMessage",
                                "Pode buscar hoje!"),
                        HttpStatus.OK);

        assertThat(order.getString("status")).isEqualTo("PRONTO");
        List<Map<String, Object>> contacts = awaitContacts(orderId, 1);
        assertThat(provider.sentTo(otherPhone))
                .containsExactly(
                        new RecordingWhatsAppNotificationProvider.SentMessage(
                                otherPhone, "Pode buscar hoje!"));
        assertThat(provider.sentTo(mainPhone)).isEmpty();
        assertThat(contacts.get(0))
                .containsEntry("phone_id", otherPhoneId)
                .containsEntry("conversation", "Pode buscar hoje!")
                .containsEntry("device_status", "PRONTO");
    }

    @Test
    void shouldRenderReadyTemplate_whenNoCustomMessage() {
        int orderId = order("EM_ANDAMENTO");

        patchStatus(orderId, Map.of("status", "PRONTO", "notifyCustomer", true), HttpStatus.OK);

        awaitContacts(orderId, 1);
        assertThat(provider.sentTo(mainPhone))
                .extracting(RecordingWhatsAppNotificationProvider.SentMessage::text)
                .containsExactly("Olá Notifica Cliente, a OS #" + orderId + " está pronta.");
    }

    @Test
    void shouldKeepStatusAndRecordFailedContact_whenProviderFails() {
        provider.failFor(mainPhone);
        int orderId = order("EM_ANDAMENTO");

        JsonPath order =
                patchStatus(
                        orderId, Map.of("status", "PRONTO", "notifyCustomer", true), HttpStatus.OK);

        assertThat(order.getString("status")).isEqualTo("PRONTO");
        Map<String, Object> contact = awaitContacts(orderId, 1).get(0);
        assertThat(contact)
                .containsEntry("automated", true)
                .containsEntry("delivery_status", "FAILED")
                .containsEntry("has_made_contact", false)
                .containsEntry(
                        "conversation", "Olá Notifica Cliente, a OS #" + orderId + " está pronta.");
        assertThat(currentStatus(orderId)).isEqualTo("PRONTO");
    }

    @Test
    void shouldMarkFailedContactAsSentManually_whenFallbackIsUsed() {
        provider.failFor(mainPhone);
        int orderId = order("EM_ANDAMENTO");
        patchStatus(orderId, Map.of("status", "PRONTO", "notifyCustomer", true), HttpStatus.OK);
        int contactId = ((Number) awaitContacts(orderId, 1).get(0).get("id")).intValue();

        JsonPath marked =
                given().spec(getAuthenticatedSpec())
                        .post("/v1/customer-contacts/" + contactId + "/mark-sent")
                        .then()
                        .statusCode(HttpStatus.OK.value())
                        .extract()
                        .jsonPath();

        assertThat(marked.getInt("id")).isEqualTo(contactId);
        assertThat(contactsOf(orderId).get(0))
                .containsEntry("delivery_status", "MANUAL")
                .containsEntry("automated", false)
                .containsEntry("has_made_contact", true);
        given().spec(getAuthenticatedSpec())
                .post("/v1/customer-contacts/" + contactId + "/mark-sent")
                .then()
                .statusCode(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    void shouldNotNotify_whenTemplateIsDisabled() throws InterruptedException {
        fixtures.notificationTemplate("SERVICE_ORDER_READY", "Pronto", false);
        int orderId = order("EM_ANDAMENTO");

        patchStatus(
                orderId,
                Map.of("status", "PRONTO", "notifyCustomer", true, "customMessage", "Oi"),
                HttpStatus.OK);

        Thread.sleep(500);
        assertThat(contactsOf(orderId)).isEmpty();
        assertThat(provider.sentTo(mainPhone)).isEmpty();
    }

    @Test
    void shouldNotNotifyAgain_whenOrderIsAlreadyPronto() {
        int orderId = order("EM_ANDAMENTO");
        patchStatus(orderId, Map.of("status", "PRONTO", "notifyCustomer", true), HttpStatus.OK);
        awaitContacts(orderId, 1);

        patchStatus(orderId, Map.of("status", "PRONTO", "notifyCustomer", true), HttpStatus.OK);

        assertThat(contactsOf(orderId)).hasSize(1);
        assertThat(provider.sentTo(mainPhone)).hasSize(1);
    }

    @Test
    void shouldAcceptLegacyStatusBody_whenNotificationFieldsAreAbsent() {
        int orderId = order("EM_ANDAMENTO");

        patchStatus(orderId, Map.of("status", "PRONTO"), HttpStatus.OK);

        assertThat(currentStatus(orderId)).isEqualTo("PRONTO");
        assertThat(contactsOf(orderId)).isEmpty();
    }

    // ---------------------------------------------------------------------------------------

    private static String uniquePhone() {
        return "119" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
    }

    private int order(String status) {
        return fixtures.device(customerId, brandModelTypeId, technicianId, status);
    }

    private Map<String, Object> newOrderBody() {
        Map<String, Object> device = new HashMap<>();
        device.put("customerId", customerId);
        device.put(
                "typeBrandModel", Map.of("type", "Ventilador", "brand", "Mondial", "model", "V40"));
        device.put("colors", List.of("branco"));
        Map<String, Object> body = new HashMap<>();
        body.put("newDevice", device);
        body.put("problem", "Não liga");
        body.put("technicianId", technicianId);
        return body;
    }

    private JsonPath post(Map<String, Object> body) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .post(PATH)
                .then()
                .statusCode(HttpStatus.CREATED.value())
                .extract()
                .jsonPath();
    }

    private JsonPath patchStatus(int id, Map<String, Object> body, HttpStatus expected) {
        return given().spec(getAuthenticatedSpec())
                .body(body)
                .patch(PATH + "/" + id + "/status")
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath get(int id) {
        return given().spec(getAuthenticatedSpec())
                .get(PATH + "/" + id)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }

    private String currentStatus(int orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT device_status FROM service_orders WHERE id = ?", String.class, orderId);
    }

    private List<Map<String, Object>> contactsOf(int orderId) {
        return jdbcTemplate.queryForList(
                "SELECT * FROM customer_contact WHERE id_service_order = ? ORDER BY id", orderId);
    }

    private List<Map<String, Object>> awaitContacts(int orderId, int expected) {
        await().atMost(TIMEOUT).until(() -> contactsOf(orderId).size() >= expected);
        return contactsOf(orderId);
    }
}

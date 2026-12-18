package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsStringIgnoringCase;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/** {@code /v1/service-orders} and {@code /v1/accessories} (section 4.2), without snapshots. */
class ServiceOrderControllerIT extends AbstractIntegrationTest {

    private static final String PATH = "/v1/service-orders";

    @Autowired private ApplicationContext context;

    private IntegrationFixtures fixtures;
    private int customerId;
    private int technicianId;
    private int brandModelTypeId;

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        customerId = fixtures.customer("Ordem Cliente");
        fixtures.customerPhone(customerId, "11987654321", true, "Celular");
        technicianId = fixtures.technician("Ordem Tecnico", "T020");
        brandModelTypeId = fixtures.anyBrandModelType();
        // Option B: catalog names used by newDevice/patch bodies must exist before saving.
        fixtures.type("Ventilador");
        fixtures.brand("Mondial");
        fixtures.model("V40");
        fixtures.type("Geladeira");
        fixtures.brand("Brastemp");
        fixtures.model("Frost");
        fixtures.brand("Arno");
        fixtures.model("Silence");
    }

    @Nested
    class Open {

        @Test
        void shouldOpenOrderWithNewDeviceAndDedupedAccessories() {
            Map<String, Object> body = newDeviceBody();
            body.put("accessories", List.of("Carregador", "carregador", "Cabo USB"));

            JsonPath order = post(body, HttpStatus.CREATED);

            int id = order.getInt("id");
            assertThat(order.getString("code")).isEqualTo("OS-" + id);
            assertThat(order.getString("status")).isEqualTo("NOVO");
            assertThat(order.getInt("warrantyDays")).isEqualTo(90);
            assertThat(order.getString("customerDevice.code"))
                    .isEqualTo("AP-" + order.getInt("customerDevice.id"));
            assertThat(order.getString("customerDevice.label")).isEqualTo("Etiqueta 7");
            assertThat(order.getList("accessories.name")).hasSize(2);
            assertThat(order.getList("warnings")).isEmpty();
            assertThat(order.getInt("customer.id")).isEqualTo(customerId);
        }

        @Test
        void shouldDedupeEquivalentColors_whenOpeningWithANewDevice() {
            Map<String, Object> device = new HashMap<>();
            device.put("customerId", customerId);
            device.put(
                    "typeBrandModel",
                    Map.of("type", "Geladeira", "brand", "Brastemp", "model", "Frost"));
            device.put("colors", List.of("branco", "Branco"));
            Map<String, Object> body = new HashMap<>();
            body.put("newDevice", device);
            body.put("problem", "Não gela");

            JsonPath order = post(body, HttpStatus.CREATED);

            assertThat(order.getList("customerDevice.colors", String.class))
                    .containsExactly("branco");
        }

        @Test
        void shouldPersistVoltageOnNewDeviceAndExposeItInOrderResponses() {
            Map<String, Object> body = newDeviceBody();
            newDeviceOf(body).put("voltage", "V127");

            JsonPath order = post(body, HttpStatus.CREATED);

            assertThat(order.getString("customerDevice.voltage")).isEqualTo("V127");
            int id = order.getInt("id");
            int customerDeviceId = order.getInt("customerDevice.id");
            assertThat(
                            jdbcTemplate.queryForObject(
                                    "SELECT voltage FROM customer_devices WHERE id = ?",
                                    String.class,
                                    customerDeviceId))
                    .isEqualTo("V127");
            assertThat(get(PATH + "/" + id, HttpStatus.OK).getString("customerDevice.voltage"))
                    .isEqualTo("V127");
        }

        @Test
        void shouldRejectInvalidVoltageOnNewDevice() {
            Map<String, Object> body = newDeviceBody();
            newDeviceOf(body).put("voltage", "V999");
            int ordersBefore = count("service_orders");
            int devicesBefore = count("customer_devices");

            JsonPath rejected = post(body, HttpStatus.BAD_REQUEST);

            assertThat(rejected.getString("code")).isEqualTo("erro.validacao");
            assertThat(rejected.getString("detail")).contains("V999");
            assertThat(count("service_orders")).isEqualTo(ordersBefore);
            assertThat(count("customer_devices")).isEqualTo(devicesBefore);
        }

        @Test
        void shouldRejectMissingCatalogItemsOnNewDeviceWithoutCreatingThem() {
            Map<String, Object> body = newDeviceBody();
            newDeviceOf(body)
                    .put(
                            "typeBrandModel",
                            Map.of(
                                    "type", "Tipo Fantasma",
                                    "brand", "Marca Fantasma",
                                    "model", "Modelo Fantasma"));
            int typesBefore = count("types");
            int brandsBefore = count("brands");
            int modelsBefore = count("models");
            int ordersBefore = count("service_orders");
            int devicesBefore = count("customer_devices");

            JsonPath rejected = post(body, HttpStatus.BAD_REQUEST);

            assertThat(rejected.getString("code")).isEqualTo("erro.validacao");
            assertThat(rejected.getString("detail"))
                    .contains("Tipo 'Tipo Fantasma' não existe no catálogo")
                    .contains("Marca 'Marca Fantasma' não existe no catálogo")
                    .contains("Modelo 'Modelo Fantasma' não existe no catálogo");
            assertThat(count("types")).isEqualTo(typesBefore);
            assertThat(count("brands")).isEqualTo(brandsBefore);
            assertThat(count("models")).isEqualTo(modelsBefore);
            assertThat(count("service_orders")).isEqualTo(ordersBefore);
            assertThat(count("customer_devices")).isEqualTo(devicesBefore);
        }

        @Test
        void shouldOnlyCreateTheCombinationWhenCatalogItemsAlreadyExist() {
            int typesBefore = count("types");
            int brandsBefore = count("brands");
            int modelsBefore = count("models");
            assertThat(
                            jdbcTemplate.queryForObject(
                                    "SELECT COUNT(*) FROM brands_models_types bmt"
                                            + " JOIN types t ON t.id = bmt.id_type"
                                            + " JOIN brands b ON b.id = bmt.id_brand"
                                            + " JOIN models m ON m.id = bmt.id_model"
                                            + " WHERE t.name_key = 'ventilador'"
                                            + " AND b.name_key = 'mondial'"
                                            + " AND m.name_key = 'v40'",
                                    Integer.class))
                    .isZero();

            JsonPath order = post(newDeviceBody(), HttpStatus.CREATED);

            assertThat(order.getString("customerDevice.type")).isEqualTo("ventilador");
            assertThat(order.getString("customerDevice.brand")).isEqualTo("mondial");
            assertThat(order.getString("customerDevice.model")).isEqualTo("v40");
            assertThat(count("types")).isEqualTo(typesBefore);
            assertThat(count("brands")).isEqualTo(brandsBefore);
            assertThat(count("models")).isEqualTo(modelsBefore);
            assertThat(
                            jdbcTemplate.queryForObject(
                                    "SELECT COUNT(*) FROM brands_models_types bmt"
                                            + " JOIN types t ON t.id = bmt.id_type"
                                            + " JOIN brands b ON b.id = bmt.id_brand"
                                            + " JOIN models m ON m.id = bmt.id_model"
                                            + " WHERE t.name_key = 'ventilador'"
                                            + " AND b.name_key = 'mondial'"
                                            + " AND m.name_key = 'v40'",
                                    Integer.class))
                    .isEqualTo(1);
        }

        @Test
        void shouldRejectBodyWithBothOrNoDevice() {
            Map<String, Object> neither = newDeviceBody();
            neither.remove("newDevice");
            post(neither, HttpStatus.BAD_REQUEST);

            Map<String, Object> both = newDeviceBody();
            both.put("customerDeviceId", deviceOf(order("ENTREGUE")));
            post(both, HttpStatus.BAD_REQUEST);
        }

        @Test
        void shouldReopenDeviceAndRejectSecondOpenOrder() {
            int delivered = order("ENTREGUE");
            int device = deviceOf(delivered);

            JsonPath reentry = post(reentryBody(device), HttpStatus.CREATED);
            assertThat(reentry.getInt("customerDevice.id")).isEqualTo(device);
            assertThat(reentry.getList("otherOrdersOfSameDevice.id")).containsExactly(delivered);

            JsonPath conflict = post(reentryBody(device), HttpStatus.CONFLICT);
            assertThat(conflict.getString("code")).isEqualTo("customer-device.has-open-order");
        }

        @Test
        void shouldRejectDisposedDevice() {
            int device = deviceOf(order("DESCARTADO"));

            assertThat(post(reentryBody(device), HttpStatus.CONFLICT).getString("code"))
                    .isEqualTo("customer-device.disposed");
        }

        @Test
        void shouldRejectDeliveredOriginWhenDeviceWasDiscardedLater() {
            int delivered = order("ENTREGUE");
            int device = deviceOf(delivered);
            orderOnDevice(device, "DESCARTADO");
            Map<String, Object> body = reentryBody(device);
            body.put("originOrderId", delivered);

            assertThat(post(body, HttpStatus.CONFLICT).getString("code"))
                    .isEqualTo("customer-device.disposed");
        }

        @Test
        void shouldRejectRevisionWithoutDeliveredOrder() {
            Map<String, Object> body = newDeviceBody();
            body.put("revision", true);

            assertThat(post(body, HttpStatus.CONFLICT).getString("code"))
                    .isEqualTo("service-order.no-previous-delivered-order");
        }

        @Test
        void shouldRejectOriginOrderOfAnotherDevice() {
            int origin = order("ENTREGUE");
            int device = deviceOf(order("ENTREGUE"));
            Map<String, Object> body = reentryBody(device);
            body.put("originOrderId", origin);

            JsonPath rejected = post(body, HttpStatus.BAD_REQUEST);

            assertThat(rejected.getString("code")).isEqualTo("requisicao.invalida");
            assertThat(rejected.getString("detail")).contains("outro aparelho");
        }

        @Test
        void shouldAcceptRevisionWithExpiredWarrantyAndZeroCharges() {
            int origin = delivered(LocalDate.of(2023, 5, 1), 90);
            Map<String, Object> body = reentryBody(deviceOf(origin));
            body.put("revision", true);
            body.put("originOrderId", origin);
            body.put("budgetFee", 80);

            JsonPath order = post(body, HttpStatus.CREATED);

            assertThat(order.getList("warnings")).containsExactly("warranty.expired");
            assertThat(order.getString("originWarrantyUntil")).isEqualTo("2023-07-30");
            assertThat(order.getBoolean("revision")).isTrue();
            assertThat(order.getInt("originOrderId")).isEqualTo(origin);
            assertThat(order.getDouble("budgetFee")).isZero();
            assertThat(order.getList("history.field")).contains("warranty_note");
        }

        @Test
        void shouldWarnWhenOriginHasNoWarranty() {
            int origin = delivered(LocalDate.now().minusDays(3), 0);
            Map<String, Object> body = reentryBody(deviceOf(origin));
            body.put("revision", true);
            body.put("originOrderId", origin);

            assertThat(post(body, HttpStatus.CREATED).getList("warnings"))
                    .containsExactly("warranty.none");
        }

        @Test
        void shouldCreateOneOrderForRepeatedIdempotencyKey() {
            String key = UUID.randomUUID().toString();
            Map<String, Object> body = newDeviceBody();

            int first =
                    given().spec(auth())
                            .header("Idempotency-Key", key)
                            .body(body)
                            .post(PATH)
                            .then()
                            .statusCode(HttpStatus.CREATED.value())
                            .extract()
                            .jsonPath()
                            .getInt("id");
            int second =
                    given().spec(auth())
                            .header("Idempotency-Key", key)
                            .body(body)
                            .post(PATH)
                            .then()
                            .statusCode(HttpStatus.CREATED.value())
                            .extract()
                            .jsonPath()
                            .getInt("id");

            assertThat(second).isEqualTo(first);
            assertThat(
                            jdbcTemplate.queryForObject(
                                    "SELECT COUNT(*) FROM service_orders o JOIN customer_devices cd"
                                            + " ON cd.id = o.id_customer_device"
                                            + " WHERE cd.id_customer = ?",
                                    Integer.class,
                                    customerId))
                    .isEqualTo(1);
        }

        @Test
        void shouldAllowIdempotencyKeyInCorsPreflight() {
            given().spec(SPEC)
                    .header("Origin", "http://127.0.0.1:8081")
                    .header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "Idempotency-Key, Content-Type")
                    .when()
                    .options(PATH)
                    .then()
                    .statusCode(HttpStatus.OK.value())
                    .header(
                            "Access-Control-Allow-Headers",
                            containsStringIgnoringCase("Idempotency-Key"));
        }
    }

    @Nested
    class Read {

        @Test
        void shouldReturnDetailWithWarrantyAndDeviceHistory() {
            int delivered = delivered(LocalDate.now().minusDays(10), 90);
            int current = orderOnDevice(deviceOf(delivered), "EM_ANDAMENTO");

            JsonPath detail = get(PATH + "/" + delivered, HttpStatus.OK);

            assertThat(detail.getBoolean("inWarranty")).isTrue();
            assertThat(detail.getString("warrantyUntil"))
                    .isEqualTo(LocalDate.now().plusDays(80).toString());
            assertThat(detail.getList("otherOrdersOfSameDevice.id")).containsExactly(current);
            assertThat(detail.getBoolean("canUndoClose")).isFalse();
        }

        @Test
        void shouldReturnCustomerNotesInDetail() {
            jdbcTemplate.update(
                    "UPDATE customers SET notes = ? WHERE id = ?",
                    "Cliente prefere contato por WhatsApp",
                    customerId);
            int id = order("NOVO");

            JsonPath detail = get(PATH + "/" + id, HttpStatus.OK);

            assertThat(detail.getString("customer.notes"))
                    .isEqualTo("Cliente prefere contato por WhatsApp");
        }

        @Test
        void shouldReturnNullCustomerNotesWhenCustomerHasNone() {
            int id = order("NOVO");

            JsonPath detail = get(PATH + "/" + id, HttpStatus.OK);

            // JacksonConfig omits nulls API-wide (NON_NULL), so absent is the null contract.
            assertThat(detail.getString("customer.name")).isEqualTo("Ordem Cliente");
            assertThat(detail.getString("customer.notes")).isNull();
        }

        @Test
        void shouldAnswer404ForUnknownOrder() {
            get(PATH + "/999999", HttpStatus.NOT_FOUND);
        }

        @Test
        void shouldListWithFiltersAndPagination() {
            order("NOVO");
            order("NOVO");
            int other = fixtures.technician("Outro Tecnico", "T021");
            int byOther = order("PRONTO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET id_technician = ? WHERE id = ?", other, byOther);

            JsonPath page = get(PATH + "?status=NOVO&size=1&page=0", HttpStatus.OK);
            assertThat(page.getLong("totalElements")).isEqualTo(2);
            assertThat(page.getList("content")).hasSize(1);

            JsonPath byTechnician = get(PATH + "?technicianId=" + other, HttpStatus.OK);
            assertThat(byTechnician.getList("content.id")).containsExactly(byOther);
        }

        @Test
        void shouldSortByCustomerNameIgnoringAccentsAndCase_whenSortingByName() {
            int ana = fixtures.customer("Ana Souza", "52998224725", "feminino", "ana@example.com");
            int beatriz =
                    fixtures.customer(
                            "beatriz Costa", "11144477735", "feminino", "beatriz@example.com");
            int erica =
                    fixtures.customer("Érica Lima", "75386544020", "feminino", "erica@example.com");
            int joao =
                    fixtures.customer("João Silva", "46203912042", "masculino", "joao@example.com");
            int anaOrder = fixtures.device(ana, brandModelTypeId, technicianId, "NOVO");
            int beatrizOrder = fixtures.device(beatriz, brandModelTypeId, technicianId, "NOVO");
            int ericaOrder = fixtures.device(erica, brandModelTypeId, technicianId, "NOVO");
            int joaoOrder = fixtures.device(joao, brandModelTypeId, technicianId, "NOVO");

            JsonPath asc =
                    given().spec(auth())
                            .queryParam("sort", "name,asc")
                            .get(PATH)
                            .then()
                            .statusCode(HttpStatus.OK.value())
                            .extract()
                            .jsonPath();
            JsonPath desc =
                    given().spec(auth())
                            .queryParam("sort", "name,desc")
                            .get(PATH)
                            .then()
                            .statusCode(HttpStatus.OK.value())
                            .extract()
                            .jsonPath();

            assertThat(asc.getList("content.customerName", String.class))
                    .containsExactly("Ana Souza", "beatriz Costa", "Érica Lima", "João Silva");
            assertThat(asc.getList("content.id", Integer.class))
                    .containsExactly(anaOrder, beatrizOrder, ericaOrder, joaoOrder);
            assertThat(desc.getList("content.customerName", String.class))
                    .containsExactly("João Silva", "Érica Lima", "beatriz Costa", "Ana Souza");
            assertThat(desc.getList("content.id", Integer.class))
                    .containsExactly(joaoOrder, ericaOrder, beatrizOrder, anaOrder);
        }

        @Test
        void shouldFilterByOperationalAlert() {
            int readyOld = order("PRONTO");
            statusHistory(readyOld, "APROVADO", "PRONTO", 10);
            int readyRecent = order("PRONTO");
            statusHistory(readyRecent, "APROVADO", "PRONTO", 2);

            int waitingStale = order("AGUARDANDO");
            entryDaysAgo(waitingStale, 10);
            int notApprovedWithRecentContact = order("NAO_APROVADO");
            entryDaysAgo(notApprovedWithRecentContact, 10);
            contact(notApprovedWithRecentContact, 1);

            assertThat(alertIds("READY_AWAITING_PICKUP")).containsExactly(readyOld);
            assertThat(alertIds("WITHOUT_CONTACT")).containsExactly(waitingStale);
            assertThat(alertIds("ready_awaiting_pickup")).containsExactly(readyOld);

            given().spec(auth())
                    .queryParam("alert", "UNKNOWN")
                    .get(PATH)
                    .then()
                    .statusCode(HttpStatus.BAD_REQUEST.value());
        }

        @Test
        void shouldFilterByNeedsAttentionAlert() {
            int urgentOnly = order("NOVO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET has_urgency = true WHERE id = ?", urgentOnly);
            int revisionOnly = order("EM_ANDAMENTO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET is_revision = true WHERE id = ?", revisionOnly);
            int urgentRevision = order("AGUARDANDO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET has_urgency = true, is_revision = true WHERE id = ?",
                    urgentRevision);
            order("NOVO");
            int closedRevision = order("ENTREGUE");
            jdbcTemplate.update(
                    "UPDATE service_orders SET is_revision = true WHERE id = ?", closedRevision);
            int discardedUrgent = order("DESCARTADO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET has_urgency = true WHERE id = ?", discardedUrgent);

            assertThat(alertIds("NEEDS_ATTENTION"))
                    .containsExactlyInAnyOrder(urgentOnly, revisionOnly, urgentRevision);
            assertThat(alertIds("needs_attention"))
                    .containsExactlyInAnyOrder(urgentOnly, revisionOnly, urgentRevision);
        }

        @Test
        void shouldFindByOrderAndDeviceCodes() {
            JsonPath created = post(newDeviceBody(), HttpStatus.CREATED);
            int id = created.getInt("id");
            int device = created.getInt("customerDevice.id");
            order("NOVO");

            for (String q : List.of("OS-" + id, "os " + id, "#" + id, String.valueOf(id))) {
                assertThat(search(q).getList("content.id", Integer.class))
                        .as(q)
                        .containsExactly(id);
            }
            for (String q : List.of("ap-" + device, "AP " + device)) {
                assertThat(search(q).getList("content.customerDeviceId", Integer.class))
                        .as(q)
                        .containsOnly(device);
            }
        }

        @Test
        void shouldFindByCustomerTypeAndBrandOnly() {
            JsonPath created = post(newDeviceBody(), HttpStatus.CREATED);
            int id = created.getInt("id");
            int generic = order("NOVO");
            jdbcTemplate.update(
                    "UPDATE customer_devices SET serial_number = 'SN-LOTEF-001' WHERE id = ?",
                    created.getInt("customerDevice.id"));
            int other = fixtures.customer("Rita Outra", "52998224725", "feminino", "r@example.com");
            fixtures.customerPhone(other, "11955550001", true, "Celular");
            fixtures.device(other, brandModelTypeId, technicianId, "NOVO");

            assertThat(ids("Ventilador")).containsExactly(id);
            assertThat(ids("mondial")).containsExactly(id);
            assertThat(ids("Ordem Cliente")).containsExactlyInAnyOrder(id, generic);
            assertThat(ids("Etiqueta")).as("label").isEmpty();
            assertThat(ids("V40")).as("model").isEmpty();
            assertThat(ids("SN-LOTEF-001")).as("serial number").isEmpty();
            assertThat(ids("Ordem 4321")).as("text mixed with a number").isEmpty();
        }

        @Test
        void shouldFindByWholePhoneOrDocumentOnly() {
            int id = order("NOVO");
            int other = fixtures.customer("Rita Outra", "52998224725", "feminino", "r@example.com");
            fixtures.customerPhone(other, "11955554321", true, "Celular");
            int otherOrder = fixtures.device(other, brandModelTypeId, technicianId, "NOVO");
            int company =
                    fixtures.customer("Oficina Alfa", "12ABC34501DE35", null, "a@example.com");
            int companyOrder = fixtures.device(company, brandModelTypeId, technicianId, "NOVO");

            for (String q : List.of("317.814.770-51", "31781477051")) {
                assertThat(ids(q)).as(q).containsExactly(id);
            }
            for (String q : List.of("(11) 98765-4321", "11987654321", "98765-4321", "8765-4321")) {
                assertThat(ids(q)).as(q).containsExactly(id);
            }
            assertThat(ids("5555-4321")).containsExactly(otherOrder);
            assertThat(ids("12.ABC.345/01DE-35")).containsExactly(companyOrder);
            assertThat(ids("78147705")).as("piece of a CPF").isEmpty();
            assertThat(ids("1198765432")).as("phone missing its last digit").isEmpty();
        }

        @Test
        void shouldReturnStatistics() {
            order("NOVO");

            assertThat(get(PATH + "/statistics", HttpStatus.OK).getMap("")).isNotEmpty();
        }

        @Test
        void shouldSuggestAccessoriesForType() {
            Map<String, Object> body = newDeviceBody();
            body.put("accessories", List.of("Fonte"));
            post(body, HttpStatus.CREATED);

            JsonPath result = get("/v1/accessories?q=fon", HttpStatus.OK);

            assertThat(result.getList("results.name")).containsExactly("Fonte");
            assertThat(result.getList("suggestions.name")).contains("Fonte");
        }
    }

    @Nested
    class Update {

        @Test
        void shouldPatchOpenOrder() {
            int id = order("EM_ANDAMENTO");

            JsonPath order =
                    patch(
                            PATH + "/" + id,
                            Map.of(
                                    "problem",
                                    "Troca de motor",
                                    "serviceValue",
                                    300,
                                    "warrantyDays",
                                    30,
                                    "accessories",
                                    List.of("Tampa")),
                            HttpStatus.OK);

            assertThat(order.getString("problem")).isEqualTo("Troca de motor");
            assertThat(order.getDouble("serviceValue")).isEqualTo(300.0);
            assertThat(order.getInt("warrantyDays")).isEqualTo(30);
            assertThat(order.getList("accessories.name")).containsExactly("Tampa");
        }

        @Test
        void shouldRejectPatchOnClosedOrder() {
            int id = order("ENTREGUE");

            assertThat(
                            patch(PATH + "/" + id, Map.of("problem", "x"), HttpStatus.CONFLICT)
                                    .getString("code"))
                    .isEqualTo("service-order.closed");
        }

        @Test
        void shouldRejectDepartureDateOnOpenOrder() {
            int id = order("NOVO");

            assertThat(
                            patch(
                                            PATH + "/" + id,
                                            Map.of("departureDate", "2024-01-01T10:00:00"),
                                            HttpStatus.BAD_REQUEST)
                                    .getString("code"))
                    .isEqualTo("service-order.departure-date-not-allowed-open");
        }

        @Test
        void shouldRejectChargeOnRevision() {
            int id = order("NOVO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET is_revision = true, budget_fee = 0, service_value = 0"
                            + " WHERE id = ?",
                    id);

            assertThat(
                            patch(PATH + "/" + id, Map.of("serviceValue", 10), HttpStatus.CONFLICT)
                                    .getString("code"))
                    .isEqualTo("service-order.revision-not-chargeable");
        }

        @Test
        void shouldCorrectDepartureDateOnlyWhenClosed() {
            int closed = delivered(LocalDate.of(2023, 5, 1), 90);
            int open = order("NOVO");

            JsonPath corrected =
                    patch(
                            PATH + "/" + closed + "/departure-date",
                            Map.of("departureDate", "2023-05-03T09:00:00"),
                            HttpStatus.OK);
            assertThat(corrected.getString("departureDate")).startsWith("2023-05-03T09:00");

            assertThat(
                            patch(
                                            PATH + "/" + open + "/departure-date",
                                            Map.of("departureDate", "2023-05-03T09:00:00"),
                                            HttpStatus.BAD_REQUEST)
                                    .getString("code"))
                    .isEqualTo("service-order.departure-date-not-allowed-open");
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void shouldClearAndRestoreWarrantyAroundNaoAprovado() {
            int id = order("EM_ANDAMENTO");
            jdbcTemplate.update("UPDATE service_orders SET warranty_days = 60 WHERE id = ?", id);

            assertThat(status(id, "NAO_APROVADO", HttpStatus.OK).<Object>get("warrantyDays"))
                    .isNull();
            assertThat(status(id, "APROVADO", HttpStatus.OK).getInt("warrantyDays")).isEqualTo(60);
        }

        @Test
        void shouldRejectStatusChangeOnClosedOrder() {
            int id = order("ENTREGUE");

            assertThat(status(id, "NOVO", HttpStatus.CONFLICT).getString("code"))
                    .isEqualTo("service-order.closed");
        }

        @Test
        void shouldUndoCloseWithinWindow() {
            int id = order("PRONTO");
            JsonPath closed = status(id, "ENTREGUE", HttpStatus.OK);
            assertThat(closed.getBoolean("canUndoClose")).isTrue();

            JsonPath undone = postEmpty(PATH + "/" + id + "/undo-close", HttpStatus.OK);

            assertThat(undone.getString("status")).isEqualTo("PRONTO");
            assertThat(undone.getString("departureDate")).isNull();
        }

        @Test
        void shouldRejectUndoCloseOutsideWindow() {
            int id = order("PRONTO");
            status(id, "ENTREGUE", HttpStatus.OK);
            jdbcTemplate.update(
                    "UPDATE service_orders SET closed_at = closed_at - INTERVAL '5 hours' WHERE id = ?",
                    id);

            assertThat(
                            postEmpty(PATH + "/" + id + "/undo-close", HttpStatus.CONFLICT)
                                    .getString("code"))
                    .isEqualTo("service-order.undo-window-expired");
        }

        @Test
        void shouldRejectUndoCloseWithSubsequentOrder() {
            int id = order("PRONTO");
            status(id, "ENTREGUE", HttpStatus.OK);
            post(reentryBody(deviceOf(id)), HttpStatus.CREATED);

            assertThat(
                            postEmpty(PATH + "/" + id + "/undo-close", HttpStatus.CONFLICT)
                                    .getString("code"))
                    .isEqualTo("service-order.has-subsequent-order");
        }

        @Test
        void shouldSetUrgencyIdempotentlyAndRejectOnClosed() {
            int id = order("NOVO");

            patch(PATH + "/" + id + "/urgency", Map.of("urgency", true), HttpStatus.OK);
            assertThat(
                            patch(
                                            PATH + "/" + id + "/urgency",
                                            Map.of("urgency", true),
                                            HttpStatus.OK)
                                    .getBoolean("urgency"))
                    .isTrue();

            int closed = order("ENTREGUE");
            patch(PATH + "/" + closed + "/urgency", Map.of("urgency", true), HttpStatus.CONFLICT);
        }

        @Test
        void shouldMarkRevisionWithOriginAndKeepOriginWhenUnmarked() {
            int origin = delivered(LocalDate.now().minusDays(5), 90);
            int id = orderOnDevice(deviceOf(origin), "NOVO");

            JsonPath marked =
                    patch(
                            PATH + "/" + id + "/revision",
                            Map.of("revision", true, "originOrderId", origin),
                            HttpStatus.OK);
            assertThat(marked.getBoolean("revision")).isTrue();
            assertThat(marked.getList("warnings")).isEmpty();
            assertThat(marked.getDouble("budgetFee")).isZero();

            JsonPath unmarked =
                    patch(PATH + "/" + id + "/revision", Map.of("revision", false), HttpStatus.OK);
            assertThat(unmarked.getBoolean("revision")).isFalse();
            assertThat(unmarked.getInt("originOrderId")).isEqualTo(origin);
        }

        @Test
        void shouldRejectRevisionOriginOfAnotherDevice() {
            int origin = order("ENTREGUE");
            int id = order("NOVO");

            assertThat(
                            patch(
                                            PATH + "/" + id + "/revision",
                                            Map.of("revision", true, "originOrderId", origin),
                                            HttpStatus.BAD_REQUEST)
                                    .getString("code"))
                    .isEqualTo("requisicao.invalida");
        }

        @Test
        void shouldRejectRevisionWithPaymentsAndPaymentOnRevision() {
            int origin = delivered(LocalDate.now().minusDays(5), 90);
            int paid = orderOnDevice(deviceOf(origin), "EM_ANDAMENTO");
            fixtures.payment(paid, "pix", "10.00", "Caixa");

            assertThat(
                            patch(
                                            PATH + "/" + paid + "/revision",
                                            Map.of("revision", true),
                                            HttpStatus.CONFLICT)
                                    .getString("code"))
                    .isEqualTo("service-order.has-payments");

            // One open order per device (decision 3): the paid order is delivered before the
            // revision reuses the physical device.
            status(paid, "ENTREGUE", HttpStatus.OK);
            int revision = orderOnDevice(deviceOf(origin), "EM_ANDAMENTO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET is_revision = true WHERE id = ?", revision);
            given().spec(auth())
                    .body(
                            Map.of(
                                    "deviceId", revision,
                                    "paymentType", "pix",
                                    "value", 10,
                                    "category", "servicos",
                                    "receivedBy", "Caixa"))
                    .post("/v1/payment")
                    .then()
                    .statusCode(HttpStatus.CONFLICT.value());
        }
    }

    // ---------------------------------------------------------------------------------------

    /** WORKS-51: customer, type/brand/model and colors live only on the physical device. */
    @Nested
    class CustomerDeviceSource {

        @Test
        void shouldPersistOnlyTheCustomerDeviceLink_whenOpeningAndUpdatingAnOrder() {
            JsonPath created = post(newDeviceBody(), HttpStatus.CREATED);
            int id = created.getInt("id");
            int customerDeviceId = created.getInt("customerDevice.id");

            JsonPath updated =
                    patch(
                            PATH + "/" + id,
                            Map.of("problem", "Não liga nem na tomada"),
                            HttpStatus.OK);

            assertThat(deviceOf(id)).isEqualTo(customerDeviceId);
            assertThat(
                            jdbcTemplate.queryForList(
                                    "SELECT column_name FROM information_schema.columns"
                                            + " WHERE table_schema = current_schema()"
                                            + " AND table_name = 'service_orders'"
                                            + " AND column_name IN ('id_customer',"
                                            + " 'id_brand_model_type', 'color_ids')",
                                    String.class))
                    .isEmpty();
            for (JsonPath order : List.of(created, updated)) {
                assertThat(order.getInt("customer.id")).isEqualTo(customerId);
                assertThat(order.getInt("customerDevice.id")).isEqualTo(customerDeviceId);
                assertThat(order.getString("customerDevice.type")).isEqualTo("ventilador");
                assertThat(order.getString("customerDevice.brand")).isEqualTo("mondial");
                assertThat(order.getString("customerDevice.model")).isEqualTo("v40");
                assertThat(order.getList("customerDevice.colors", String.class))
                        .containsExactly("branco");
            }
            assertThat(updated.getString("problem")).isEqualTo("Não liga nem na tomada");
        }

        @Test
        void shouldReadModelAndColorsFromTheDevice_whenTheDeviceCatalogChanges() {
            JsonPath created = post(newDeviceBody(), HttpStatus.CREATED);
            int id = created.getInt("id");
            int customerDeviceId = created.getInt("customerDevice.id");
            Long orderVersion = orderVersion(id);

            patch(
                    "/v1/customer-devices/" + customerDeviceId,
                    Map.of(
                            "typeBrandModel",
                            Map.of("type", "Ventilador", "brand", "Arno", "model", "Silence"),
                            "colors",
                            List.of("preto", "cinza")),
                    HttpStatus.OK);

            JsonPath order = get(PATH + "/" + id, HttpStatus.OK);
            assertThat(order.getString("customerDevice.brand")).isEqualTo("arno");
            assertThat(order.getString("customerDevice.model")).isEqualTo("silence");
            assertThat(order.getList("customerDevice.colors", String.class))
                    .containsExactly("cinza", "preto");
            // CustomerDeviceCommands no longer copies the catalog to the orders of the device.
            assertThat(orderVersion(id)).isEqualTo(orderVersion);
        }

        private Long orderVersion(int orderId) {
            return jdbcTemplate.queryForObject(
                    "SELECT version FROM service_orders WHERE id = ?", Long.class, orderId);
        }
    }

    private RequestSpecification auth() {
        return getAuthenticatedSpec();
    }

    private int order(String status) {
        return fixtures.device(customerId, brandModelTypeId, technicianId, status);
    }

    /** Another order on the same physical device (closed orders get a departure date). */
    private int orderOnDevice(int customerDeviceId, String status) {
        int id = order(status);
        jdbcTemplate.update(
                "UPDATE service_orders SET id_customer_device = ?, entry_date = now() WHERE id = ?",
                customerDeviceId,
                id);
        return id;
    }

    private int delivered(LocalDate departure, int warrantyDays) {
        int id = order("ENTREGUE");
        jdbcTemplate.update(
                "UPDATE service_orders SET departure_date = ?::date + time '10:00', warranty_days = ?,"
                        + " entry_date = ?::date - 5 WHERE id = ?",
                departure.toString(),
                warrantyDays,
                departure.toString(),
                id);
        return id;
    }

    private int deviceOf(int orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT id_customer_device FROM service_orders WHERE id = ?",
                Integer.class,
                orderId);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> newDeviceOf(Map<String, Object> body) {
        return (Map<String, Object>) body.get("newDevice");
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private Map<String, Object> newDeviceBody() {
        Map<String, Object> device = new HashMap<>();
        device.put("customerId", customerId);
        device.put(
                "typeBrandModel", Map.of("type", "Ventilador", "brand", "Mondial", "model", "V40"));
        device.put("colors", List.of("branco"));
        device.put("label", "Etiqueta 7");
        Map<String, Object> body = new HashMap<>();
        body.put("newDevice", device);
        body.put("problem", "Não liga");
        body.put("technicianId", technicianId);
        return body;
    }

    private Map<String, Object> reentryBody(int customerDeviceId) {
        Map<String, Object> body = new HashMap<>();
        body.put("customerDeviceId", customerDeviceId);
        body.put("problem", "Voltou");
        return body;
    }

    private JsonPath post(Map<String, Object> body, HttpStatus expected) {
        return given().spec(auth())
                .body(body)
                .post(PATH)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath postEmpty(String path, HttpStatus expected) {
        return given().spec(auth())
                .post(path)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath patch(String path, Map<String, Object> body, HttpStatus expected) {
        return given().spec(auth())
                .body(body)
                .patch(path)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath get(String path, HttpStatus expected) {
        return given().spec(auth())
                .get(path)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath search(String q) {
        return given().spec(auth())
                .queryParam("q", q)
                .get(PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath();
    }

    private List<Integer> ids(String q) {
        return search(q).getList("content.id", Integer.class);
    }

    private List<Integer> alertIds(String alert) {
        return given().spec(auth())
                .queryParam("alert", alert)
                .get(PATH)
                .then()
                .statusCode(HttpStatus.OK.value())
                .extract()
                .jsonPath()
                .getList("content.id", Integer.class);
    }

    private void entryDaysAgo(int orderId, int days) {
        jdbcTemplate.update(
                "UPDATE service_orders SET entry_date = CURRENT_TIMESTAMP - make_interval(days => ?)"
                        + " WHERE id = ?",
                days,
                orderId);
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

    private void contact(int orderId, int daysAgo) {
        jdbcTemplate.update(
                "INSERT INTO customer_contact (id_service_order, id_technician, phone, type,"
                        + " has_made_contact, last_contact, conversation, device_status)"
                        + " VALUES (?, ?, '9876543210', 'ligacao', true,"
                        + " CURRENT_TIMESTAMP - make_interval(days => ?), 'Contato',"
                        + " 'NAO_APROVADO')",
                orderId,
                technicianId,
                daysAgo);
    }

    private JsonPath status(int id, String status, HttpStatus expected) {
        return patch(PATH + "/" + id + "/status", Map.of("status", status), expected);
    }
}

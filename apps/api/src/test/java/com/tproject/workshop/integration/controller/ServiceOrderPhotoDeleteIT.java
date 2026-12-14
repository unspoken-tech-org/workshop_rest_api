package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.SwitchablePhotoStorage;
import com.tproject.workshop.service.auth.JwtService;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/** {@code DELETE /v1/service-orders/{id}/photos/{photoId}} against a real S3-compatible server. */
class ServiceOrderPhotoDeleteIT extends AbstractIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final int MAIN_SIZE = 2048;
    private static final int THUMB_SIZE = 256;

    @Autowired private ApplicationContext context;
    @Autowired private SwitchablePhotoStorage photoStorage;
    @Autowired private JwtService jwtService;

    private IntegrationFixtures fixtures;
    private long adminKeyId;
    private int technicianId;
    private int otherTechnicianId;
    private int customerId;
    private int brandModelTypeId;
    private int orderId;

    @BeforeEach
    void seed() {
        photoStorage.useS3();
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        adminKeyId = fixtures.adminApiKey();
        fixtures.serviceApiKey();
        technicianId = fixtures.technician("Carlos", "11999990000");
        otherTechnicianId = fixtures.technician("Ana", "11999990001");
        customerId = fixtures.customer("Cliente Foto");
        brandModelTypeId = fixtures.anyBrandModelType();
        orderId = order("NOVO");
    }

    @Test
    void shouldDeleteConfirmedPhotoAndRecordAuthorInHistory() {
        long photoId = confirmedPhoto(orderId);
        Map<String, Object> photo = photoRow(photoId);
        Map<String, Object> orderBefore = orderRow(orderId);

        delete(orderId, photoId, otherTechnicianId, HttpStatus.NO_CONTENT);

        assertThat(exists(photoId)).isFalse();
        assertThat(photoStorage.head((String) photo.get("storage_key"))).isEmpty();
        assertThat(photoStorage.head((String) photo.get("thumbnail_key"))).isEmpty();
        List<Map<String, Object>> history = photoHistory(orderId);
        assertThat(history).hasSize(1);
        assertThat(history.getFirst())
                .containsEntry("old_value", "DEFEITO")
                .containsEntry("new_value", photo.get("photo_uuid").toString())
                .containsEntry("id_technician", otherTechnicianId);
        assertThat(orderRow(orderId)).isEqualTo(orderBefore);
    }

    @Test
    void shouldDeletePendingPhotoWithoutTechnicianAndWithoutHistory() {
        long photoId = uploadedPendingPhoto(orderId);
        Map<String, Object> photo = photoRow(photoId);

        delete(orderId, photoId, null, HttpStatus.NO_CONTENT);

        assertThat(exists(photoId)).isFalse();
        assertThat(photoStorage.head((String) photo.get("storage_key"))).isEmpty();
        assertThat(photoHistory(orderId)).isEmpty();
    }

    @Test
    void shouldReturn400_whenConfirmedPhotoHasNoTechnician() {
        long photoId = confirmedPhoto(orderId);

        JsonPath problem = delete(orderId, photoId, null, HttpStatus.BAD_REQUEST);

        assertThat(problem.getString("code")).isEqualTo("erro.validacao");
        assertKept(photoId);
    }

    @Test
    void shouldReturn400_whenTechnicianDoesNotExist() {
        long photoId = confirmedPhoto(orderId);

        JsonPath problem = delete(orderId, photoId, technicianId + 1000, HttpStatus.BAD_REQUEST);

        assertThat(problem.getString("code")).isEqualTo("erro.validacao");
        assertKept(photoId);
    }

    @Test
    void shouldReturn404_whenPhotoDoesNotExistOrBelongsToAnotherOrder() {
        long photoId = confirmedPhoto(orderId);
        int otherOrder = order("NOVO");

        delete(orderId, photoId + 1000, technicianId, HttpStatus.NOT_FOUND);
        delete(otherOrder, photoId, technicianId, HttpStatus.NOT_FOUND);

        assertKept(photoId);
    }

    @Test
    void shouldReturn502AndKeepPhoto_whenStorageIsUnavailable() {
        long photoId = confirmedPhoto(orderId);
        photoStorage.useUnavailable();

        JsonPath problem = delete(orderId, photoId, technicianId, HttpStatus.BAD_GATEWAY);

        assertThat(problem.getString("code")).isEqualTo("photo-storage.unavailable");
        assertThat(exists(photoId)).isTrue();
        assertThat(photoHistory(orderId)).isEmpty();
    }

    @Test
    void shouldDeleteRow_whenObjectsAreAlreadyMissing() {
        long photoId = confirmedPhoto(orderId);
        Map<String, Object> photo = photoRow(photoId);
        photoStorage.delete((String) photo.get("storage_key"));
        photoStorage.delete((String) photo.get("thumbnail_key"));

        delete(orderId, photoId, technicianId, HttpStatus.NO_CONTENT);

        assertThat(exists(photoId)).isFalse();
        assertThat(photoHistory(orderId)).hasSize(1);
    }

    @Test
    void shouldDeletePhotoOfClosedOrder() {
        long photoId = confirmedPhoto(orderId);
        jdbcTemplate.update(
                "UPDATE service_orders SET device_status = 'ENTREGUE' WHERE id = ?", orderId);

        delete(orderId, photoId, technicianId, HttpStatus.NO_CONTENT);

        assertThat(exists(photoId)).isFalse();
        assertThat(photoHistory(orderId)).hasSize(1);
    }

    @Test
    void shouldReturn401_whenThereIsNoToken() {
        long photoId = confirmedPhoto(orderId);

        given().spec(SPEC)
                .delete(path(orderId) + "/" + photoId + "?technicianId=" + technicianId)
                .then()
                .statusCode(HttpStatus.UNAUTHORIZED.value());

        assertKept(photoId);
    }

    @Test
    void shouldReturn403_whenRoleIsNotAllowed() {
        long photoId = confirmedPhoto(orderId);
        String token =
                jwtService.generateAccessToken(
                        "guest",
                        Map.of("apiKeyId", adminKeyId, "roles", List.of("ROLE_GUEST"), "tv", 0));

        given().spec(SPEC)
                .header("Authorization", "Bearer " + token)
                .delete(path(orderId) + "/" + photoId + "?technicianId=" + technicianId)
                .then()
                .statusCode(HttpStatus.FORBIDDEN.value());

        assertKept(photoId);
    }

    // ---------------------------------------------------------------- helpers

    private void assertKept(long photoId) {
        Map<String, Object> photo = photoRow(photoId);
        assertThat(photoStorage.head((String) photo.get("storage_key"))).isPresent();
        assertThat(photoStorage.head((String) photo.get("thumbnail_key"))).isPresent();
        assertThat(photoHistory(orderId)).isEmpty();
    }

    private String path(int order) {
        return "/v1/service-orders/" + order + "/photos";
    }

    private JsonPath delete(int order, long photoId, Integer technician, HttpStatus expected) {
        RequestSpecification request = given().spec(getServiceAuthenticatedSpec());
        if (technician != null) {
            request = request.queryParam("technicianId", technician);
        }
        return request.delete(path(order) + "/" + photoId)
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private long uploadedPendingPhoto(int order) {
        Map<String, Object> body = new HashMap<>();
        body.put("category", "DEFEITO");
        body.put("technicianId", technicianId);
        body.put("contentType", "image/webp");
        body.put("sizeBytes", MAIN_SIZE);
        body.put("thumbnailSizeBytes", THUMB_SIZE);
        body.put("width", 1600);
        body.put("height", 1200);
        JsonPath intent =
                given().spec(getServiceAuthenticatedSpec())
                        .body(body)
                        .post(path(order))
                        .then()
                        .statusCode(HttpStatus.CREATED.value())
                        .extract()
                        .jsonPath();
        assertThat(put(intent.getString("uploadUrl"), MAIN_SIZE)).isEqualTo(200);
        assertThat(put(intent.getString("thumbnailUploadUrl"), THUMB_SIZE)).isEqualTo(200);
        return intent.getLong("photoId");
    }

    private long confirmedPhoto(int order) {
        long photoId = uploadedPendingPhoto(order);
        given().spec(getServiceAuthenticatedSpec())
                .post(path(order) + "/" + photoId + "/confirm")
                .then()
                .statusCode(HttpStatus.OK.value());
        return photoId;
    }

    private static int put(String url, int size) {
        try {
            return HTTP.send(
                            HttpRequest.newBuilder(URI.create(url))
                                    .header("Content-Type", "image/webp")
                                    .PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[size]))
                                    .build(),
                            HttpResponse.BodyHandlers.discarding())
                    .statusCode();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int order(String status) {
        return fixtures.device(customerId, brandModelTypeId, technicianId, status);
    }

    private boolean exists(long photoId) {
        return jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM service_order_photos WHERE id = ?)",
                Boolean.class,
                photoId);
    }

    private Map<String, Object> photoRow(long photoId) {
        return jdbcTemplate.queryForMap("SELECT * FROM service_order_photos WHERE id = ?", photoId);
    }

    private Map<String, Object> orderRow(int order) {
        return jdbcTemplate.queryForMap("SELECT * FROM service_orders WHERE id = ?", order);
    }

    private List<Map<String, Object>> photoHistory(int order) {
        return jdbcTemplate.queryForList(
                "SELECT * FROM service_order_history"
                        + " WHERE id_service_order = ? AND field_name = 'photo_deleted'",
                order);
    }
}

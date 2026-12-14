package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.config.TimeConfig;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.SwitchablePhotoStorage;
import com.tproject.workshop.service.auth.JwtService;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

/** {@code GET /v1/service-orders/{id}/photos}: listing, deletions trail and ETag/304. */
class ServiceOrderPhotoListingIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;
    @Autowired private SwitchablePhotoStorage photoStorage;
    @Autowired private JwtService jwtService;

    private IntegrationFixtures fixtures;
    private long adminKeyId;
    private int technicianId;
    private int orderId;

    @BeforeEach
    void seed() {
        photoStorage.useS3();
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        adminKeyId = fixtures.adminApiKey();
        fixtures.serviceApiKey();
        technicianId = fixtures.technician("Carlos", "11999990000");
        int customerId = fixtures.customer("Cliente Foto");
        orderId = fixtures.device(customerId, fixtures.anyBrandModelType(), technicianId, "NOVO");
    }

    @Test
    void shouldListConfirmedPhotosByCategoryThenCreatedAt() {
        Instant base = Instant.parse("2026-12-08T20:00:00Z");
        long pronto = insertPhoto("PRONTO", "CONFIRMED", base);
        long defeito2 = insertPhoto("DEFEITO", "CONFIRMED", base.plusSeconds(30));
        long entrada = insertPhoto("ENTRADA", "CONFIRMED", base.plusSeconds(60));
        long defeito1 = insertPhoto("DEFEITO", "CONFIRMED", base.plusSeconds(10));
        insertPhoto("ENTRADA", "PENDING", base);

        JsonPath list = list(orderId).then().statusCode(200).extract().jsonPath();

        assertThat(list.getInt("count")).isEqualTo(4);
        assertThat(list.getInt("max")).isEqualTo(8);
        assertThat(list.getList("items.id", Long.class))
                .containsExactly(entrada, defeito1, defeito2, pronto);
        assertThat(list.getString("items[0].technician.name")).isEqualTo("Carlos");
        assertThat(list.getString("items[0].createdAt")).isEqualTo("2026-12-08T20:01:00Z");
        assertThat(list.getString("items[2].url")).contains("OS-" + orderId + "-DEFEITO-2");
        assertThat(list.getList("deletions")).isEmpty();
    }

    @Test
    void shouldListDeletionsNewestFirstInUtc() {
        LocalDateTime older = LocalDateTime.of(2026, 12, 9, 7, 2);
        insertHistory("photo_deleted", "ENTRADA", older, technicianId);
        insertHistory("photo_deleted", "PRONTO", older.plusHours(1), null);
        insertHistory("device_status", "NOVO", older.plusHours(2), technicianId);

        JsonPath list = list(orderId).then().statusCode(200).extract().jsonPath();

        assertThat(list.getList("deletions.category")).containsExactly("PRONTO", "ENTRADA");
        assertThat(list.getString("deletions[0].deletedAt"))
                .isEqualTo(utc(older.plusHours(1)).toString());
        assertThat((Object) list.get("deletions[0].technician")).isNull();
        assertThat(list.getString("deletions[1].deletedAt")).isEqualTo(utc(older).toString());
        assertThat(list.getInt("deletions[1].technician.id")).isEqualTo(technicianId);
        assertThat(list.getString("deletions[1].technician.name")).isEqualTo("Carlos");
    }

    @Test
    void shouldAnswer304_whenIfNoneMatchEqualsTheETag() {
        insertPhoto("ENTRADA", "CONFIRMED", Instant.now().minusSeconds(60));
        String etag = list(orderId).then().statusCode(200).extract().header("ETag");
        assertThat(etag).isNotBlank();

        Response second = list(orderId, etag);

        assertThat(second.statusCode()).isEqualTo(304);
        assertThat(second.header("ETag")).isEqualTo(etag);
        assertThat(second.asString()).isEmpty();
    }

    @Test
    void shouldChangeTheETag_whenAPhotoIsConfirmed() {
        long photoId = insertPhoto("ENTRADA", "PENDING", Instant.now().minusSeconds(60));
        String etag = list(orderId).header("ETag");

        jdbcTemplate.update(
                "UPDATE service_order_photos SET status = 'CONFIRMED', confirmed_at = now()"
                        + " WHERE id = ?",
                photoId);

        Response after = list(orderId, etag);
        assertThat(after.statusCode()).isEqualTo(200);
        assertThat(after.header("ETag")).isNotEqualTo(etag);
    }

    @Test
    void shouldChangeTheETag_whenAPhotoIsDeleted() {
        long photoId = insertPhoto("ENTRADA", "CONFIRMED", Instant.now().minusSeconds(60));
        String etag = list(orderId).header("ETag");

        jdbcTemplate.update("DELETE FROM service_order_photos WHERE id = ?", photoId);
        insertHistory("photo_deleted", "ENTRADA", LocalDateTime.now(), technicianId);

        Response after = list(orderId, etag);
        assertThat(after.statusCode()).isEqualTo(200);
        assertThat(after.header("ETag")).isNotEqualTo(etag);
        assertThat(after.jsonPath().getInt("count")).isZero();
    }

    @Test
    void shouldKeepTheETagAndReuseUrls_insideAndAcrossSigningWindows() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-08T20:00:30Z"));
        photoStorage.useS3(clock);
        insertPhoto("ENTRADA", "CONFIRMED", Instant.now().minusSeconds(60));

        Response first = list(orderId);
        Response sameWindow = list(orderId);
        clock.advance(Duration.ofMinutes(20));
        Response nextWindow = list(orderId);

        assertThat(sameWindow.jsonPath().getString("items[0].url"))
                .isEqualTo(first.jsonPath().getString("items[0].url"));
        assertThat(sameWindow.jsonPath().getString("items[0].thumbnailUrl"))
                .isEqualTo(first.jsonPath().getString("items[0].thumbnailUrl"));
        assertThat(nextWindow.jsonPath().getString("items[0].url"))
                .isNotEqualTo(first.jsonPath().getString("items[0].url"));
        assertThat(nextWindow.header("ETag")).isEqualTo(first.header("ETag"));
    }

    @Test
    void shouldReflectADeleteThroughTheApi_inTheListingAndTheETag() {
        long kept = confirmedPhoto("ENTRADA");
        long deleted = confirmedPhoto("DEFEITO");
        Response before = list(orderId);
        assertThat(before.jsonPath().getInt("count")).isEqualTo(2);
        String e1 = before.header("ETag");

        given().spec(getServiceAuthenticatedSpec())
                .queryParam("technicianId", technicianId)
                .delete(path(orderId) + "/" + deleted)
                .then()
                .statusCode(HttpStatus.NO_CONTENT.value());

        Response after = list(orderId, e1);
        assertThat(after.statusCode()).isEqualTo(200);
        assertThat(after.header("ETag")).isNotEqualTo(e1);
        JsonPath body = after.jsonPath();
        assertThat(body.getInt("count")).isEqualTo(1);
        assertThat(body.getList("items.id", Long.class)).containsExactly(kept);
        assertThat(body.getString("deletions[0].category")).isEqualTo("DEFEITO");
        assertThat(body.getInt("deletions[0].technician.id")).isEqualTo(technicianId);
        assertThat(body.getString("deletions[0].deletedAt")).endsWith("Z");
    }

    @Test
    void shouldReturn404_whenOrderDoesNotExist() {
        list(orderId + 1000).then().statusCode(HttpStatus.NOT_FOUND.value());
    }

    @Test
    void shouldReturn401_whenThereIsNoToken() {
        given().spec(SPEC).get(path(orderId)).then().statusCode(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void shouldReturn403_whenRoleIsNotAllowed() {
        String token =
                jwtService.generateAccessToken(
                        "guest",
                        Map.of("apiKeyId", adminKeyId, "roles", List.of("ROLE_GUEST"), "tv", 0));

        given().spec(SPEC)
                .header("Authorization", "Bearer " + token)
                .get(path(orderId))
                .then()
                .statusCode(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void shouldAllowAdmin() {
        given().spec(getAuthenticatedSpec()).get(path(orderId)).then().statusCode(200);
    }

    // ---------------------------------------------------------------- helpers

    private String path(int order) {
        return "/v1/service-orders/" + order + "/photos";
    }

    private Response list(int order) {
        return given().spec(getServiceAuthenticatedSpec()).get(path(order));
    }

    private Response list(int order, String ifNoneMatch) {
        return given().spec(getServiceAuthenticatedSpec())
                .header("If-None-Match", ifNoneMatch)
                .get(path(order));
    }

    /** A photo confirmed through intent, presigned uploads and confirm. */
    private long confirmedPhoto(String category) {
        Map<String, Object> body = new HashMap<>();
        body.put("category", category);
        body.put("technicianId", technicianId);
        body.put("contentType", "image/webp");
        body.put("sizeBytes", 2048);
        body.put("thumbnailSizeBytes", 256);
        body.put("width", 1600);
        body.put("height", 1200);
        JsonPath intent =
                given().spec(getServiceAuthenticatedSpec())
                        .body(body)
                        .post(path(orderId))
                        .then()
                        .statusCode(HttpStatus.CREATED.value())
                        .extract()
                        .jsonPath();
        put(intent.getString("uploadUrl"), 2048);
        put(intent.getString("thumbnailUploadUrl"), 256);
        long photoId = intent.getLong("photoId");
        given().spec(getServiceAuthenticatedSpec())
                .post(path(orderId) + "/" + photoId + "/confirm")
                .then()
                .statusCode(200);
        return photoId;
    }

    private static void put(String url, int size) {
        try {
            int status =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(URI.create(url))
                                            .header("Content-Type", "image/webp")
                                            .PUT(
                                                    HttpRequest.BodyPublishers.ofByteArray(
                                                            new byte[size]))
                                            .build(),
                                    HttpResponse.BodyHandlers.discarding())
                            .statusCode();
            assertThat(status).isEqualTo(200);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Instant utc(LocalDateTime workshopTime) {
        return workshopTime.atZone(TimeConfig.WORKSHOP_ZONE).toInstant();
    }

    private long insertPhoto(String category, String status, Instant createdAt) {
        UUID uuid = UUID.randomUUID();
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO service_order_photos (id_service_order, category, status, photo_uuid,
                    storage_key, thumbnail_key, content_type, size_bytes, thumbnail_size_bytes,
                    width, height, id_technician, created_at, confirmed_at)
                VALUES (?, ?, ?, ?, ?, ?, 'image/webp', 1000, 100, 1600, 1200, ?, ?,
                    CASE WHEN ? = 'CONFIRMED' THEN now() END)
                RETURNING id
                """,
                Long.class,
                orderId,
                category,
                status,
                uuid,
                "os/" + orderId + "/" + uuid + ".webp",
                "os/" + orderId + "/" + uuid + "_thumb.webp",
                technicianId,
                Timestamp.from(createdAt),
                status);
    }

    private void insertHistory(
            String field, String oldValue, LocalDateTime at, Integer technician) {
        jdbcTemplate.update(
                """
                INSERT INTO service_order_history (history_date, field_name, old_value, new_value,
                    id_service_order, id_technician)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                Timestamp.valueOf(at),
                field,
                oldValue,
                UUID.randomUUID().toString(),
                orderId,
                technician);
    }

    /** A clock the test moves forward (signing windows of the download URLs). */
    private static final class MutableClock extends Clock {

        private volatile Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return TimeConfig.WORKSHOP_ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}

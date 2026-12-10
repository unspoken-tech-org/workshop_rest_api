package com.tproject.workshop.integration.controller;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.SwitchablePhotoStorage;
import com.tproject.workshop.service.auth.JwtService;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code POST /v1/service-orders/{id}/photos} (upload intent) and {@code .../{photoId}/confirm}
 * against a real S3-compatible server: uploads go through the presigned URLs the API returns.
 */
class ServiceOrderPhotoControllerIT extends AbstractIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final int MAIN_SIZE = 2048;
    private static final int THUMB_SIZE = 256;

    @Autowired private ApplicationContext context;
    @Autowired private SwitchablePhotoStorage photoStorage;
    @Autowired private JwtService jwtService;
    @Autowired private PlatformTransactionManager transactionManager;

    private IntegrationFixtures fixtures;
    private long adminKeyId;
    private int technicianId;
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
        customerId = fixtures.customer("Cliente Foto");
        brandModelTypeId = fixtures.anyBrandModelType();
        orderId = order("NOVO");
    }

    @Nested
    class Intent {

        @Test
        void shouldCreatePendingPhotoWithTwoPresignedUploads() {
            Instant before = Instant.now();

            JsonPath intent = intent(orderId, body(), HttpStatus.CREATED);

            long photoId = intent.getLong("photoId");
            assertThat(intent.getString("uploadUrl"))
                    .startsWith("http")
                    .contains("X-Amz-Signature");
            assertThat(intent.getString("thumbnailUploadUrl"))
                    .startsWith("http")
                    .contains("_thumb.webp")
                    .isNotEqualTo(intent.getString("uploadUrl"));
            assertThat(intent.getMap("requiredHeaders"))
                    .isEqualTo(Map.of("Content-Type", "image/webp"));
            assertThat(intent.getString("expiresAt")).endsWith("Z");
            Instant expiresAt = Instant.parse(intent.getString("expiresAt"));
            assertThat(expiresAt)
                    .isBetween(
                            before.plus(Duration.ofMinutes(10)).minusSeconds(1),
                            Instant.now().plus(Duration.ofMinutes(10)).plusSeconds(1));

            Map<String, Object> row =
                    jdbcTemplate.queryForMap(
                            "SELECT * FROM service_order_photos WHERE id = ?", photoId);
            assertThat(row)
                    .containsEntry("status", "PENDING")
                    .containsEntry("category", "DEFEITO")
                    .containsEntry("content_type", "image/webp")
                    .containsEntry("size_bytes", MAIN_SIZE)
                    .containsEntry("thumbnail_size_bytes", THUMB_SIZE)
                    .containsEntry("id_technician", technicianId);
            UUID uuid = (UUID) row.get("photo_uuid");
            assertThat(row.get("storage_key")).isEqualTo("os/" + orderId + "/" + uuid + ".webp");
            assertThat(row.get("thumbnail_key"))
                    .isEqualTo("os/" + orderId + "/" + uuid + "_thumb.webp");
            assertThat(row.get("confirmed_at")).isNull();
        }

        @Test
        void shouldUseJpgKeys_whenContentTypeIsJpeg() {
            Map<String, Object> body = body();
            body.put("contentType", "image/jpeg");

            JsonPath intent = intent(orderId, body, HttpStatus.CREATED);

            assertThat(intent.getMap("requiredHeaders"))
                    .isEqualTo(Map.of("Content-Type", "image/jpeg"));
            assertThat(storageKey(intent.getLong("photoId"))).endsWith(".jpg");
        }

        @Test
        void shouldReturn409_whenEightPhotosAreConfirmed() {
            for (int i = 0; i < 8; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }

            JsonPath problem = intent(orderId, body(), HttpStatus.CONFLICT);

            assertThat(problem.getString("code")).isEqualTo("service-order.photo-limit-reached");
            assertThat(countPhotos()).isEqualTo(8);
        }

        @Test
        void shouldCountRecentPendingPhotos() {
            for (int i = 0; i < 7; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }
            insertPhoto("PENDING", Instant.now().minus(Duration.ofMinutes(9)));

            JsonPath problem = intent(orderId, body(), HttpStatus.CONFLICT);

            assertThat(problem.getString("code")).isEqualTo("service-order.photo-limit-reached");
        }

        @Test
        void shouldNotCountExpiredPendingPhotos() {
            for (int i = 0; i < 7; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }
            insertPhoto("PENDING", Instant.now().minus(Duration.ofMinutes(11)));

            intent(orderId, body(), HttpStatus.CREATED);

            assertThat(countPhotos()).isEqualTo(9);
        }

        @ParameterizedTest
        @MethodSource(
                "com.tproject.workshop.integration.controller.ServiceOrderPhotoControllerIT#closedStatuses")
        void shouldReturn409_whenOrderIsClosed(String status) {
            int closedOrder = order(status);

            JsonPath problem = intent(closedOrder, body(), HttpStatus.CONFLICT);

            assertThat(problem.getString("code")).isEqualTo("service-order.closed");
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldReturn404_whenOrderDoesNotExist() {
            JsonPath problem = intent(orderId + 1000, body(), HttpStatus.NOT_FOUND);

            assertThat(problem.getString("code")).isEqualTo("entity.not.found.for.request");
        }

        @ParameterizedTest
        @MethodSource(
                "com.tproject.workshop.integration.controller.ServiceOrderPhotoControllerIT#invalidFields")
        void shouldReturn400_whenFieldIsInvalid(String field, Object value) {
            Map<String, Object> body = body();
            body.put(field, value);

            JsonPath problem = intent(orderId, body, HttpStatus.BAD_REQUEST);

            assertThat(problem.getString("code")).isEqualTo("erro.validacao");
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldReturn400_whenTechnicianDoesNotExist() {
            Map<String, Object> body = body();
            body.put("technicianId", technicianId + 1000);

            JsonPath problem = intent(orderId, body, HttpStatus.BAD_REQUEST);

            assertThat(problem.getString("code")).isEqualTo("erro.validacao");
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldReturn502AndKeepNoPendingPhoto_whenStorageIsDown() {
            photoStorage.useUnavailable();

            JsonPath problem = intent(orderId, body(), HttpStatus.BAD_GATEWAY);

            assertThat(problem.getString("code")).isEqualTo("photo-storage.unavailable");
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldWaitForTheOrderLockAndRecount_whenAnotherWriterHoldsIt() {
            for (int i = 0; i < 7; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }
            RequestSpecification spec = getServiceAuthenticatedSpec();
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                CompletableFuture<Integer> call =
                        withOrderLocked(() -> {
                            CompletableFuture<Integer> pending =
                                    CompletableFuture.supplyAsync(
                                            () ->
                                                    given().spec(spec)
                                                            .body(body())
                                                            .post(path(orderId))
                                                            .statusCode(),
                                            pool);
                            awaitLockWaiters(1);
                            assertThat(pending).isNotDone();
                            // The lock holder takes the last slot before releasing the order.
                            insertPhoto("CONFIRMED", Instant.now().minusSeconds(30));
                            return pending;
                        });

                assertThat(call.orTimeout(60, TimeUnit.SECONDS).join())
                        .isEqualTo(HttpStatus.CONFLICT.value());
                assertThat(countPhotos()).isEqualTo(8);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void shouldAcceptExactlyOne_whenTwoIntentsRaceForTheLastSlot() throws Exception {
            for (int i = 0; i < 7; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }
            RequestSpecification spec = getServiceAuthenticatedSpec();
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                List<CompletableFuture<Integer>> calls = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    calls.add(
                            CompletableFuture.supplyAsync(
                                    () -> {
                                        await(start);
                                        return given().spec(spec)
                                                .body(body())
                                                .post(path(orderId))
                                                .statusCode();
                                    },
                                    pool));
                }
                start.countDown();
                List<Integer> statuses =
                        calls.stream()
                                .map(call -> call.orTimeout(60, TimeUnit.SECONDS).join())
                                .toList();

                assertThat(statuses)
                        .containsExactlyInAnyOrder(
                                HttpStatus.CREATED.value(), HttpStatus.CONFLICT.value());
                assertThat(countPhotos()).isEqualTo(8);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void shouldReplayTheFirstResponse_whenIdempotencyKeyRepeats() {
            String key = UUID.randomUUID().toString();
            Map<String, Object> body = body();

            Response first =
                    given().spec(getServiceAuthenticatedSpec())
                            .header("Idempotency-Key", key)
                            .body(body)
                            .post(path(orderId));
            Response second =
                    given().spec(getServiceAuthenticatedSpec())
                            .header("Idempotency-Key", key)
                            .body(body)
                            .post(path(orderId));

            assertThat(first.statusCode()).isEqualTo(HttpStatus.CREATED.value());
            assertThat(first.header("Idempotent-Replayed")).isNull();
            assertThat(second.statusCode()).isEqualTo(HttpStatus.CREATED.value());
            assertThat(second.header("Idempotent-Replayed")).isEqualTo("true");
            assertThat(second.jsonPath().getLong("photoId"))
                    .isEqualTo(first.jsonPath().getLong("photoId"));
            assertThat(countPhotos()).isEqualTo(1);
        }
    }

    @Nested
    class Confirm {

        @Test
        void shouldConfirmUploadedPhoto() {
            JsonPath intent = intent(orderId, body(), HttpStatus.CREATED);
            long photoId = intent.getLong("photoId");
            upload(intent, MAIN_SIZE, THUMB_SIZE);

            JsonPath item = confirm(orderId, photoId, HttpStatus.OK);

            assertThat(item.getLong("id")).isEqualTo(photoId);
            assertThat(item.getString("category")).isEqualTo("DEFEITO");
            assertThat(item.getInt("technician.id")).isEqualTo(technicianId);
            assertThat(item.getString("technician.name")).isEqualTo("Carlos");
            assertThat(item.getString("createdAt")).endsWith("Z");
            assertThat(item.getString("urlExpiresAt")).endsWith("Z");
            assertThat(item.getInt("width")).isEqualTo(1600);
            assertThat(item.getInt("height")).isEqualTo(1200);
            assertThat(item.getInt("sizeBytes")).isEqualTo(MAIN_SIZE);
            assertThat(URLDecoder.decode(item.getString("url"), StandardCharsets.UTF_8))
                    .contains("attachment; filename=\"OS-" + orderId + "-DEFEITO-1.webp\"");
            assertThat(item.getString("thumbnailUrl"))
                    .contains("_thumb.webp")
                    .doesNotContain("response-content-disposition");
            assertThat(Instant.parse(item.getString("urlExpiresAt"))).isAfter(Instant.now());

            Map<String, Object> row =
                    jdbcTemplate.queryForMap(
                            "SELECT status, confirmed_at FROM service_order_photos WHERE id = ?",
                            photoId);
            assertThat(row.get("status")).isEqualTo("CONFIRMED");
            assertThat(row.get("confirmed_at")).isNotNull();

            HttpResponse<byte[]> download = get(item.getString("url"));
            assertThat(download.statusCode()).isEqualTo(200);
            assertThat(download.body()).hasSize(MAIN_SIZE);
            assertThat(get(item.getString("thumbnailUrl")).body()).hasSize(THUMB_SIZE);
        }

        @Test
        void shouldNumberPhotosInsideTheirCategory() {
            long first = uploadedPhoto("DEFEITO");
            confirm(orderId, first, HttpStatus.OK);
            confirm(orderId, uploadedPhoto("ENTRADA"), HttpStatus.OK);

            JsonPath item = confirm(orderId, uploadedPhoto("DEFEITO"), HttpStatus.OK);

            assertThat(URLDecoder.decode(item.getString("url"), StandardCharsets.UTF_8))
                    .contains("filename=\"OS-" + orderId + "-DEFEITO-2.webp\"");
        }

        @Test
        void shouldReturnTheSameItem_whenConfirmedAgain() {
            long photoId = uploadedPhoto("DEFEITO");
            JsonPath first = confirm(orderId, photoId, HttpStatus.OK);
            Object confirmedAt =
                    jdbcTemplate.queryForObject(
                            "SELECT confirmed_at FROM service_order_photos WHERE id = ?",
                            Object.class,
                            photoId);

            JsonPath again = confirm(orderId, photoId, HttpStatus.OK);

            assertThat(again.getLong("id")).isEqualTo(photoId);
            assertThat(again.getString("createdAt")).isEqualTo(first.getString("createdAt"));
            assertThat(again.getString("category")).isEqualTo(first.getString("category"));
            assertThat(
                            jdbcTemplate.queryForObject(
                                    "SELECT confirmed_at FROM service_order_photos WHERE id = ?",
                                    Object.class,
                                    photoId))
                    .isEqualTo(confirmedAt);
        }

        @Test
        void shouldReturn422AndKeepPending_whenObjectIsMissing() {
            JsonPath intent = intent(orderId, body(), HttpStatus.CREATED);
            long photoId = intent.getLong("photoId");
            // Only the full-size file is uploaded.
            assertThat(put(intent.getString("uploadUrl"), MAIN_SIZE)).isEqualTo(200);

            JsonPath problem = confirm(orderId, photoId, HttpStatus.UNPROCESSABLE_ENTITY);

            assertThat(problem.getString("code")).isEqualTo("service-order.photo-upload-invalid");
            assertThat(status(photoId)).isEqualTo("PENDING");
        }

        @Test
        void shouldReturn422_whenNothingWasUploaded() {
            long photoId = intent(orderId, body(), HttpStatus.CREATED).getLong("photoId");

            JsonPath problem = confirm(orderId, photoId, HttpStatus.UNPROCESSABLE_ENTITY);

            assertThat(problem.getString("code")).isEqualTo("service-order.photo-upload-invalid");
            assertThat(status(photoId)).isEqualTo("PENDING");
        }

        @Test
        void shouldReturn422_whenStoredSizeDiffersFromDeclared() {
            JsonPath intent = intent(orderId, body(), HttpStatus.CREATED);
            long photoId = intent.getLong("photoId");
            upload(intent, MAIN_SIZE, THUMB_SIZE);
            // Rewrite the declared size: the stored object no longer matches it.
            jdbcTemplate.update(
                    "UPDATE service_order_photos SET size_bytes = ? WHERE id = ?",
                    MAIN_SIZE + 1,
                    photoId);

            JsonPath problem = confirm(orderId, photoId, HttpStatus.UNPROCESSABLE_ENTITY);

            assertThat(problem.getString("code")).isEqualTo("service-order.photo-upload-invalid");
            assertThat(status(photoId)).isEqualTo("PENDING");
        }

        @Test
        void shouldRejectUploadOfAnotherSize_atTheStorage() {
            JsonPath intent = intent(orderId, body(), HttpStatus.CREATED);

            assertThat(put(intent.getString("uploadUrl"), MAIN_SIZE + 1)).isNotEqualTo(200);
        }

        @Test
        void shouldReturn409_whenExpiredPendingWouldExceedTheLimit() {
            long photoId = uploadedPhoto("DEFEITO");
            for (int i = 0; i < 8; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }
            jdbcTemplate.update(
                    "UPDATE service_order_photos SET created_at = ? WHERE id = ?",
                    Timestamp.from(Instant.now().minus(Duration.ofMinutes(11))),
                    photoId);

            JsonPath problem = confirm(orderId, photoId, HttpStatus.CONFLICT);

            assertThat(problem.getString("code")).isEqualTo("service-order.photo-limit-reached");
            assertThat(status(photoId)).isEqualTo("PENDING");
        }

        @Test
        void shouldConfirmExpiredPending_whenBelowTheLimit() {
            long photoId = uploadedPhoto("DEFEITO");
            jdbcTemplate.update(
                    "UPDATE service_order_photos SET created_at = ? WHERE id = ?",
                    Timestamp.from(Instant.now().minus(Duration.ofMinutes(11))),
                    photoId);

            confirm(orderId, photoId, HttpStatus.OK);

            assertThat(status(photoId)).isEqualTo("CONFIRMED");
        }

        @Test
        void shouldConfirm_whenOrderWasClosedAfterTheIntent() {
            long photoId = uploadedPhoto("PRONTO");
            jdbcTemplate.update(
                    "UPDATE service_orders SET device_status = 'ENTREGUE' WHERE id = ?", orderId);

            JsonPath item = confirm(orderId, photoId, HttpStatus.OK);

            assertThat(item.getString("category")).isEqualTo("PRONTO");
            assertThat(status(photoId)).isEqualTo("CONFIRMED");
        }

        @Test
        void shouldConfirmOnceAndAnswerTheSameItem_whenTwoConfirmsOfAnExpiredPendingRace() {
            long photoId = uploadedPhoto("DEFEITO");
            for (int i = 0; i < 7; i++) {
                insertPhoto("CONFIRMED", Instant.now().minusSeconds(60));
            }
            jdbcTemplate.update(
                    "UPDATE service_order_photos SET created_at = ? WHERE id = ?",
                    Timestamp.from(Instant.now().minus(Duration.ofMinutes(11))),
                    photoId);
            RequestSpecification spec = getServiceAuthenticatedSpec();
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                // Both pass the storage check and wait on the order lock; the second one to get
                // it must see the photo already confirmed instead of re-counting it (8 -> 409).
                List<CompletableFuture<Response>> calls =
                        withOrderLocked(() -> {
                            List<CompletableFuture<Response>> pending = new ArrayList<>();
                            for (int i = 0; i < 2; i++) {
                                pending.add(
                                        CompletableFuture.supplyAsync(
                                                () ->
                                                        given().spec(spec)
                                                                .post(
                                                                        path(orderId)
                                                                                + "/"
                                                                                + photoId
                                                                                + "/confirm"),
                                                pool));
                            }
                            awaitLockWaiters(2);
                            return pending;
                        });

                List<Response> responses =
                        calls.stream()
                                .map(call -> call.orTimeout(60, TimeUnit.SECONDS).join())
                                .toList();
                assertThat(responses)
                        .extracting(Response::statusCode)
                        .containsExactly(HttpStatus.OK.value(), HttpStatus.OK.value());
                assertThat(responses)
                        .extracting(response -> response.jsonPath().getLong("id"))
                        .containsExactly(photoId, photoId);
                assertThat(responses.get(1).jsonPath().getString("createdAt"))
                        .isEqualTo(responses.get(0).jsonPath().getString("createdAt"));
                assertThat(status(photoId)).isEqualTo("CONFIRMED");
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void shouldReturn404_whenPhotoIsDeletedBetweenTheStorageCheckAndTheLock() {
            long photoId = uploadedPhoto("DEFEITO");
            String thumbnailKey =
                    jdbcTemplate.queryForObject(
                            "SELECT thumbnail_key FROM service_order_photos WHERE id = ?",
                            String.class,
                            photoId);
            // As the cleanup job would: another connection deletes the row after the last HEAD.
            photoStorage.afterHead(
                    thumbnailKey,
                    () ->
                            CompletableFuture.runAsync(() ->
                                            jdbcTemplate.update(
                                                    "DELETE FROM service_order_photos"
                                                            + " WHERE id = ?",
                                                    photoId))
                                    .join());

            JsonPath problem = confirm(orderId, photoId, HttpStatus.NOT_FOUND);

            assertThat(problem.getString("code")).isEqualTo("entity.not.found.for.request");
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldReturn404_whenPhotoBelongsToAnotherOrder() {
            long photoId = uploadedPhoto("DEFEITO");
            int otherOrder = order("NOVO");

            confirm(otherOrder, photoId, HttpStatus.NOT_FOUND);
            confirm(orderId, photoId + 1000, HttpStatus.NOT_FOUND);
            assertThat(status(photoId)).isEqualTo("PENDING");
        }

        @Test
        void shouldReturn502AndKeepPending_whenStorageIsDown() {
            long photoId = uploadedPhoto("DEFEITO");
            photoStorage.useUnavailable();

            JsonPath problem = confirm(orderId, photoId, HttpStatus.BAD_GATEWAY);

            assertThat(problem.getString("code")).isEqualTo("photo-storage.unavailable");
            assertThat(status(photoId)).isEqualTo("PENDING");
        }
    }

    @Nested
    class Access {

        @Test
        void shouldReturn401_whenThereIsNoToken() {
            given().spec(SPEC)
                    .body(body())
                    .post(path(orderId))
                    .then()
                    .statusCode(HttpStatus.UNAUTHORIZED.value());
            given().spec(SPEC)
                    .post(path(orderId) + "/1/confirm")
                    .then()
                    .statusCode(HttpStatus.UNAUTHORIZED.value());
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldReturn403_whenRoleIsNotAllowed() {
            String token =
                    jwtService.generateAccessToken(
                            "guest",
                            Map.of(
                                    "apiKeyId",
                                    adminKeyId,
                                    "roles",
                                    List.of("ROLE_GUEST"),
                                    "tv",
                                    0));

            given().spec(SPEC)
                    .header("Authorization", "Bearer " + token)
                    .body(body())
                    .post(path(orderId))
                    .then()
                    .statusCode(HttpStatus.FORBIDDEN.value());
            given().spec(SPEC)
                    .header("Authorization", "Bearer " + token)
                    .post(path(orderId) + "/1/confirm")
                    .then()
                    .statusCode(HttpStatus.FORBIDDEN.value());
            assertThat(countPhotos()).isZero();
        }

        @Test
        void shouldAllowAdmin() {
            given().spec(getAuthenticatedSpec())
                    .body(body())
                    .post(path(orderId))
                    .then()
                    .statusCode(HttpStatus.CREATED.value());
        }
    }

    static List<String> closedStatuses() {
        return List.of("ENTREGUE", "DESCARTADO");
    }

    static List<Arguments> invalidFields() {
        return List.of(
                Arguments.of("category", "OUTRA"),
                Arguments.of("category", null),
                Arguments.of("technicianId", null),
                Arguments.of("contentType", "image/png"),
                Arguments.of("contentType", null),
                Arguments.of("sizeBytes", 0),
                Arguments.of("sizeBytes", 2_097_153),
                Arguments.of("sizeBytes", null),
                Arguments.of("thumbnailSizeBytes", 0),
                Arguments.of("thumbnailSizeBytes", 204_801),
                Arguments.of("width", 0),
                Arguments.of("width", 1601),
                Arguments.of("height", -1),
                Arguments.of("height", 1601));
    }

    // ---------------------------------------------------------------- helpers

    private String path(int order) {
        return "/v1/service-orders/" + order + "/photos";
    }

    private Map<String, Object> body() {
        Map<String, Object> body = new HashMap<>();
        body.put("category", "DEFEITO");
        body.put("technicianId", technicianId);
        body.put("contentType", "image/webp");
        body.put("sizeBytes", MAIN_SIZE);
        body.put("thumbnailSizeBytes", THUMB_SIZE);
        body.put("width", 1600);
        body.put("height", 1200);
        return body;
    }

    private JsonPath intent(int order, Map<String, Object> body, HttpStatus expected) {
        return given().spec(getServiceAuthenticatedSpec())
                .body(body)
                .post(path(order))
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    private JsonPath confirm(int order, long photoId, HttpStatus expected) {
        return given().spec(getServiceAuthenticatedSpec())
                .post(path(order) + "/" + photoId + "/confirm")
                .then()
                .statusCode(expected.value())
                .extract()
                .jsonPath();
    }

    /** A pending photo of the category whose two files are already in the storage. */
    private long uploadedPhoto(String category) {
        Map<String, Object> body = body();
        body.put("category", category);
        JsonPath intent = intent(orderId, body, HttpStatus.CREATED);
        upload(intent, MAIN_SIZE, THUMB_SIZE);
        return intent.getLong("photoId");
    }

    private void upload(JsonPath intent, int mainSize, int thumbSize) {
        assertThat(put(intent.getString("uploadUrl"), mainSize)).isEqualTo(200);
        assertThat(put(intent.getString("thumbnailUploadUrl"), thumbSize)).isEqualTo(200);
    }

    /** PUT with the required headers; Content-Length comes from the body, as in a browser. */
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

    private static HttpResponse<byte[]> get(String url) {
        try {
            return HTTP.send(
                    HttpRequest.newBuilder(URI.create(url)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int order(String status) {
        return fixtures.device(customerId, brandModelTypeId, technicianId, status);
    }

    private void insertPhoto(String status, Instant createdAt) {
        UUID uuid = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO service_order_photos (id_service_order, category, status, photo_uuid,
                    storage_key, thumbnail_key, content_type, size_bytes, thumbnail_size_bytes,
                    width, height, id_technician, created_at)
                VALUES (?, 'ENTRADA', ?, ?, ?, ?, 'image/webp', 1000, 100, 1600, 1200, ?, ?)
                """,
                orderId,
                status,
                uuid,
                "os/" + orderId + "/" + uuid + ".webp",
                "os/" + orderId + "/" + uuid + "_thumb.webp",
                technicianId,
                Timestamp.from(createdAt));
    }

    private long countPhotos() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM service_order_photos", Long.class);
    }

    private String status(long photoId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM service_order_photos WHERE id = ?", String.class, photoId);
    }

    private String storageKey(long photoId) {
        return jdbcTemplate.queryForObject(
                "SELECT storage_key FROM service_order_photos WHERE id = ?", String.class, photoId);
    }

    /**
     * Holds {@code SELECT ... FOR UPDATE} on the order in a separate transaction while {@code
     * whileLocked} runs; the lock is released (commit) when it returns.
     */
    private <T> T withOrderLocked(Supplier<T> whileLocked) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> {
                    jdbcTemplate.queryForObject(
                            "SELECT id FROM service_orders WHERE id = ? FOR UPDATE",
                            Integer.class,
                            orderId);
                    return whileLocked.get();
                });
    }

    /** Waits until {@code expected} sessions are blocked on a row lock. */
    private void awaitLockWaiters(int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (lockWaiters() < expected) {
            assertThat(System.nanoTime())
                    .as("sessions waiting on the order lock")
                    .isLessThan(deadline);
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    // Read on another connection: pg_stat_activity is a snapshot per transaction.
    private int lockWaiters() {
        return CompletableFuture.supplyAsync(() ->
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM pg_stat_activity"
                                        + " WHERE datname = current_database()"
                                        + " AND wait_event_type = 'Lock'",
                                Integer.class))
                .join();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

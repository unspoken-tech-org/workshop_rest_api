package com.tproject.workshop.integration.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.S3TestServer;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.storage.ChecksumMode;
import com.tproject.workshop.storage.PhotoKeys;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PhotoStorageProperties;
import com.tproject.workshop.storage.PresignedDownload;
import com.tproject.workshop.storage.PresignedUpload;
import com.tproject.workshop.storage.S3PhotoStorage;
import com.tproject.workshop.storage.StoredObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The S3-compatible adapter against a real S3 server ({@link S3TestServer}). The adapter is built
 * here from properties, exactly as {@code PhotoStorageConfig} builds it, so the suite keeps its
 * single Spring context (where storage stays disabled).
 */
class PhotoStorageIT extends AbstractIntegrationTest {

    private static final String WEBP = PhotoKeys.WEBP;
    private static final byte[] BODY =
            "fake-webp-bytes-0123456789".getBytes(StandardCharsets.UTF_8);
    private static final AtomicInteger BUCKETS = new AtomicInteger();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired private PhotoStorage contextPhotoStorage;

    private String bucket;
    private S3PhotoStorage storage;

    @BeforeEach
    void createBucket() {
        bucket = newBucket();
        storage = adapter(bucket, Clock.systemUTC());
    }

    @AfterEach
    void closeAdapter() {
        storage.close();
    }

    @Test
    void shouldUploadWithSignedHeaders_whenPresignedPutIsUsedAsSigned() throws Exception {
        String key = newKey();

        PresignedUpload upload = storage.presignPut(key, WEBP, BODY.length);
        HttpResponse<String> response = put(upload, BODY);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(upload.headers())
                .containsEntry("Content-Type", WEBP)
                .containsEntry("Content-Length", Integer.toString(BODY.length));
        assertThat(upload.url().getRawQuery())
                .contains("X-Amz-SignedHeaders=content-length%3Bcontent-type%3Bhost")
                .doesNotContain("x-amz-checksum")
                .doesNotContain("x-amz-sdk-checksum");
        assertThat(storage.head(key)).contains(new StoredObject(BODY.length, WEBP));
    }

    @Test
    void shouldRejectUpload_whenBodyLengthDiffersFromSignedLength() throws Exception {
        String key = newKey();
        PresignedUpload upload = storage.presignPut(key, WEBP, BODY.length);

        HttpResponse<String> response =
                put(
                        upload,
                        "much-longer-body-than-signed-0123456789".getBytes(StandardCharsets.UTF_8));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(storage.head(key)).isEmpty();
    }

    @Test
    void shouldRejectUpload_whenContentTypeDiffersFromSignedType() throws Exception {
        String key = newKey();
        PresignedUpload upload = storage.presignPut(key, WEBP, BODY.length);

        HttpResponse<String> response =
                HTTP.send(
                        HttpRequest.newBuilder(upload.url())
                                .header("Content-Type", "image/png")
                                .PUT(HttpRequest.BodyPublishers.ofByteArray(BODY))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(storage.head(key)).isEmpty();
    }

    @Test
    void shouldDownloadBytes_whenPresignedGetIsUsed() throws Exception {
        String key = uploaded();

        PresignedDownload download = storage.presignGet(key, Optional.empty());
        HttpResponse<byte[]> response = get(download.url());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(BODY);
        assertThat(response.headers().firstValue("Content-Disposition")).isEmpty();
        assertThat(download.url().getRawQuery()).doesNotContain("response-content-disposition");
    }

    @Test
    void shouldSetContentDisposition_whenRequestedOnPresignedGet() throws Exception {
        String key = uploaded();
        String disposition = "attachment; filename=\"OS-42-entrada-1.webp\"";

        PresignedDownload download = storage.presignGet(key, Optional.of(disposition));
        HttpResponse<byte[]> response = get(download.url());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Disposition")).contains(disposition);
    }

    @Test
    void shouldReturnSameDownloadUrl_whileSigningWindowLastsAndNewUrlAfterwards() {
        String key = newKey();
        MutableClock clock = new MutableClock(Instant.parse("2026-01-15T10:03:27Z"));
        try (S3PhotoStorage fixed = adapter(bucket, clock)) {
            PresignedDownload first = fixed.presignGet(key, Optional.empty());
            clock.set(Instant.parse("2026-01-15T10:09:59Z"));
            PresignedDownload sameWindow = fixed.presignGet(key, Optional.empty());
            clock.set(Instant.parse("2026-01-15T10:10:00Z"));
            PresignedDownload nextWindow = fixed.presignGet(key, Optional.empty());

            assertThat(sameWindow).isEqualTo(first);
            // Signed at the rounded instant of the injected clock, valid for 15 minutes.
            assertThat(first.url().getRawQuery())
                    .contains("X-Amz-Date=20260115T100000Z")
                    .contains("X-Amz-Expires=900");
            assertThat(first.expiresAt()).isEqualTo(Instant.parse("2026-01-15T10:15:00Z"));
            assertThat(nextWindow.url()).isNotEqualTo(first.url());
            assertThat(nextWindow.url().getRawQuery())
                    .contains("X-Amz-Date=20260115T101000Z")
                    .contains("X-Amz-Expires=900");
            assertThat(nextWindow.expiresAt()).isEqualTo(Instant.parse("2026-01-15T10:25:00Z"));
        }
    }

    @Test
    void shouldRejectDownload_whenPresignedUrlExpired() throws Exception {
        String key = uploaded();
        Clock twentyMinutesAgo = Clock.offset(Clock.systemUTC(), Duration.ofMinutes(-20));
        try (S3PhotoStorage past = adapter(bucket, twentyMinutesAgo)) {
            PresignedDownload download = past.presignGet(key, Optional.empty());

            HttpResponse<byte[]> response = get(download.url());

            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(new String(response.body(), StandardCharsets.UTF_8))
                    .containsIgnoringCase("expired");
        }
    }

    @Test
    void shouldRejectUpload_whenPresignedUrlExpired() throws Exception {
        String key = newKey();
        Clock elevenMinutesAgo = Clock.offset(Clock.systemUTC(), Duration.ofMinutes(-11));
        try (S3PhotoStorage past = adapter(bucket, elevenMinutesAgo)) {
            PresignedUpload upload = past.presignPut(key, WEBP, BODY.length);

            HttpResponse<String> response = put(upload, BODY);

            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.body()).containsIgnoringCase("expired");
            assertThat(storage.head(key)).isEmpty();
        }
    }

    @Test
    void shouldReturnMetadata_whenObjectExists() throws Exception {
        String key = uploaded();

        assertThat(storage.head(key)).contains(new StoredObject(BODY.length, WEBP));
    }

    @Test
    void shouldReturnEmpty_whenObjectIsAbsent() {
        assertThat(storage.head(newKey())).isEmpty();
    }

    @Test
    void shouldDeleteObject_whenPresent() throws Exception {
        String key = uploaded();

        storage.delete(key);

        assertThat(storage.head(key)).isEmpty();
    }

    @Test
    void shouldSucceed_whenDeletingAbsentObject() {
        String key = newKey();

        storage.delete(key);

        assertThat(storage.head(key)).isEmpty();
    }

    @Test
    void shouldUseAnotherBucket_whenOnlyPropertiesChange() throws Exception {
        String otherBucket = newBucket();
        try (S3PhotoStorage other = adapter(otherBucket, Clock.systemUTC())) {
            String key = newKey();

            assertThat(put(other.presignPut(key, WEBP, BODY.length), BODY).statusCode())
                    .isEqualTo(200);

            assertThat(other.head(key)).contains(new StoredObject(BODY.length, WEBP));
            assertThat(get(other.presignGet(key, Optional.empty()).url()).body()).isEqualTo(BODY);
            assertThat(storage.head(key)).isEmpty();
        }
    }

    @Test
    void shouldRaiseUnavailable_whenStorageIsUnreachable() {
        PhotoStorageProperties unreachable = properties("http://127.0.0.1:1", bucket);
        try (S3PhotoStorage broken = S3PhotoStorage.create(unreachable, Clock.systemUTC())) {
            assertThatThrownBy(() -> broken.head(newKey()))
                    .isInstanceOf(PhotoStorageUnavailableException.class)
                    .extracting(e -> ((PhotoStorageUnavailableException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PHOTO_STORAGE_UNAVAILABLE);
        }
    }

    @Test
    void shouldRaiseUnavailable_whenStorageRejectsCredentials() throws Exception {
        String key = uploaded();
        PhotoStorageProperties valid = properties(S3TestServer.endpoint(), bucket);
        PhotoStorageProperties wrongSecret =
                new PhotoStorageProperties(
                        true,
                        valid.endpoint(),
                        valid.bucket(),
                        valid.region(),
                        valid.pathStyle(),
                        valid.chunkedEncoding(),
                        valid.checksumValidation(),
                        valid.accessKey(),
                        "wrong-secret-key-0123456789",
                        null,
                        null,
                        null);
        try (S3PhotoStorage rejected = S3PhotoStorage.create(wrongSecret, Clock.systemUTC())) {
            assertThatThrownBy(() -> rejected.head(key))
                    .isInstanceOf(PhotoStorageUnavailableException.class);
            assertThatThrownBy(() -> rejected.delete(key))
                    .isInstanceOf(PhotoStorageUnavailableException.class);
        }
        assertThat(storage.head(key)).contains(new StoredObject(BODY.length, WEBP));
    }

    @Test
    void shouldStartContextWithUnconfiguredStorage_whenStorageIsDisabled() {
        assertThat(contextPhotoStorage).isNotInstanceOf(S3PhotoStorage.class);
        assertThatThrownBy(() -> contextPhotoStorage.head("os/1/x.webp"))
                .isInstanceOf(PhotoStorageUnavailableException.class);
    }

    private static String newBucket() {
        String name =
                "photos-it-"
                        + BUCKETS.incrementAndGet()
                        + "-"
                        + UUID.randomUUID().toString().substring(0, 8);
        S3TestServer.createBucket(name);
        return name;
    }

    private static String newKey() {
        return PhotoKeys.original(42, UUID.randomUUID(), WEBP);
    }

    private String uploaded() throws IOException, InterruptedException {
        String key = newKey();
        assertThat(put(storage.presignPut(key, WEBP, BODY.length), BODY).statusCode())
                .isEqualTo(200);
        return key;
    }

    private static S3PhotoStorage adapter(String bucket, Clock clock) {
        return S3PhotoStorage.create(properties(S3TestServer.endpoint(), bucket), clock);
    }

    private static PhotoStorageProperties properties(String endpoint, String bucket) {
        return new PhotoStorageProperties(
                true,
                endpoint,
                bucket,
                S3TestServer.REGION,
                true,
                false,
                ChecksumMode.WHEN_REQUIRED,
                S3TestServer.ACCESS_KEY,
                S3TestServer.SECRET_KEY,
                null,
                null,
                null);
    }

    private static HttpResponse<String> put(PresignedUpload upload, byte[] body)
            throws IOException, InterruptedException {
        // Content-Length is computed by the client from the body (it is a restricted header).
        return HTTP.send(
                HttpRequest.newBuilder(upload.url())
                        .header("Content-Type", upload.headers().get("Content-Type"))
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<byte[]> get(URI url) throws IOException, InterruptedException {
        return HTTP.send(
                HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** Clock moved by the test, to cross signing windows deterministically. */
    private static final class MutableClock extends Clock {

        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public java.time.ZoneId getZone() {
            return TestClock.DEFAULT_ZONE;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}

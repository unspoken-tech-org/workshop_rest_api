package com.tproject.workshop.integration.labelscan;

import static com.tproject.workshop.integration.labelscan.LabelScanSupport.png;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.sample;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.scan;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.scanId;
import static com.tproject.workshop.integration.labelscan.LabelScanSupport.webp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.SwitchablePhotoStorage;
import com.tproject.workshop.labelscan.LabelScanRetentionService;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** WORKS-163: opt-in failure sample ({@code PUT .../sample}) and the retention job. */
class LabelScanSampleIT extends AbstractIntegrationTest {

    @Autowired private ApplicationContext context;
    @Autowired private SwitchablePhotoStorage photoStorage;
    @Autowired private LabelScanRetentionService retention;

    private int customerId;

    @BeforeEach
    void seed() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        fixtures.adminApiKey();
        fixtures.serviceApiKey();
        customerId = fixtures.customer("Cliente Amostra");
    }

    @Test
    void shouldSaveSampleOnceAndReplayIdempotently_whenScanHadQualityIssue() {
        photoStorage.useS3();
        String scanId =
                scan(getAuthenticatedSpec(), customerId, webp("GLARE"))
                        .statusCode(201)
                        .body("sampleOptInAvailable", equalTo(true))
                        .extract()
                        .path("scanId");

        String savedAt =
                sample(getAuthenticatedSpec(), scanId, webp("GLARE"))
                        .statusCode(200)
                        .body("scanId", equalTo(scanId))
                        .extract()
                        .path("savedAt");
        String replay =
                sample(getAuthenticatedSpec(), scanId, webp("OTHER"))
                        .statusCode(200)
                        .extract()
                        .path("savedAt");

        assertThat(replay).isEqualTo(savedAt);
        Map<String, Object> row =
                jdbcTemplate.queryForMap(
                        """
                        SELECT sample_trigger_reason, sample_quality_issue, sample_content_type,
                            sample_size_bytes, sample_sha256,
                            sample_expires_at - sample_saved_at AS ttl
                        FROM label_scans WHERE id = ?::uuid
                        """,
                        scanId);
        assertThat(row.get("sample_trigger_reason")).isEqualTo("QUALITY_ISSUE");
        assertThat(row.get("sample_quality_issue")).isEqualTo("GLARE");
        assertThat(row.get("sample_content_type")).isEqualTo("image/webp");
        assertThat(row.get("sample_size_bytes")).isEqualTo(webp("GLARE").length);
        assertThat(row.get("sample_sha256").toString()).hasSize(64);
        assertThat(row.get("ttl").toString()).contains("90 days");
        assertThat(photoStorage.head("label-scan-samples/" + scanId + ".webp")).isPresent();
    }

    @Test
    void shouldAcceptEmptyExtractionAsTrigger() {
        photoStorage.useS3();
        String scanId = scanId(getAuthenticatedSpec(), customerId, "EMPTY");

        sample(getAuthenticatedSpec(), scanId, webp("EMPTY")).statusCode(200);

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT sample_trigger_reason FROM label_scans WHERE id = ?::uuid",
                                String.class,
                                scanId))
                .isEqualTo("EMPTY_EXTRACTION");
    }

    @Test
    void shouldReturn409_whenScanIsNotEligibleOrStorageIsNotConfigured() {
        String readable = scanId(getAuthenticatedSpec(), customerId, "FULL");
        String blurry = scanId(getAuthenticatedSpec(), customerId, "BLURRY");

        sample(getAuthenticatedSpec(), blurry, webp("BLURRY"))
                .statusCode(409)
                .body("code", equalTo("label-scan.sample-not-eligible"));
        photoStorage.useS3();
        sample(getAuthenticatedSpec(), readable, webp("FULL"))
                .statusCode(409)
                .body("code", equalTo("label-scan.sample-not-eligible"));
    }

    @Test
    void shouldReturn400_404_413_415_forInvalidRequests() {
        photoStorage.useS3();
        String scanId = scanId(getAuthenticatedSpec(), customerId, "BLURRY");
        byte[] big = new byte[921_601];
        System.arraycopy(webp("BLURRY"), 0, big, 0, 12);

        sample(getAuthenticatedSpec(), "not-a-uuid", webp("BLURRY"))
                .statusCode(400)
                .body("code", equalTo("erro.validacao"));
        sample(getAuthenticatedSpec(), scanId, null).statusCode(400);
        sample(getAuthenticatedSpec(), UUID.randomUUID().toString(), webp("BLURRY"))
                .statusCode(404);
        sample(getAuthenticatedSpec(), scanId, big)
                .statusCode(413)
                .body("code", equalTo("payload.too.large"));
        sample(getAuthenticatedSpec(), scanId, png())
                .statusCode(415)
                .body("code", equalTo("label-scan.unsupported-media"));
    }

    @Test
    void shouldReturn502WithoutPartialSample_whenStorageFails() {
        String scanId = scanId(getAuthenticatedSpec(), customerId, "BLURRY");
        photoStorage.useUnavailable();

        sample(getAuthenticatedSpec(), scanId, webp("BLURRY"))
                .statusCode(502)
                .body("code", equalTo("photo-storage.unavailable"));

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT sample_saved_at FROM label_scans WHERE id = ?::uuid",
                                Object.class,
                                scanId))
                .isNull();
    }

    @Test
    void shouldPurgeExpiredSamplesAndScansOlderThan12Months() {
        photoStorage.useS3();
        String expired = scanId(getAuthenticatedSpec(), customerId, "BLURRY");
        sample(getAuthenticatedSpec(), expired, webp("BLURRY")).statusCode(200);
        String fresh = scanId(getAuthenticatedSpec(), customerId, "TOO_DARK");
        sample(getAuthenticatedSpec(), fresh, webp("TOO_DARK")).statusCode(200);
        String old = scanId(getAuthenticatedSpec(), customerId, "FULL");
        jdbcTemplate.update(
                "UPDATE label_scans SET sample_expires_at = now() - interval '1 day' WHERE id = ?::uuid",
                expired);
        jdbcTemplate.update(
                "UPDATE label_scans SET created_at = now() - interval '13 months' WHERE id = ?::uuid",
                old);

        retention.run();

        assertThat(photoStorage.head("label-scan-samples/" + expired + ".webp")).isEmpty();
        assertThat(photoStorage.head("label-scan-samples/" + fresh + ".webp")).isPresent();
        assertThat(
                        jdbcTemplate.queryForMap(
                                "SELECT sample_saved_at, sample_sha256, sample_expires_at FROM label_scans WHERE id = ?::uuid",
                                expired))
                .allSatisfy((k, v) -> assertThat(v).isNull());
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT sample_saved_at IS NOT NULL FROM label_scans WHERE id = ?::uuid",
                                Boolean.class,
                                fresh))
                .isTrue();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM label_scans WHERE id = ?::uuid",
                                Long.class,
                                old))
                .isZero();
    }

    @Test
    void shouldKeepSampleColumns_whenStorageFailsDuringRetention() {
        photoStorage.useS3();
        String expired = scanId(getAuthenticatedSpec(), customerId, "BLURRY");
        sample(getAuthenticatedSpec(), expired, webp("BLURRY")).statusCode(200);
        jdbcTemplate.update(
                "UPDATE label_scans SET sample_expires_at = now() - interval '1 day' WHERE id = ?::uuid",
                expired);
        photoStorage.useUnavailable();

        retention.purgeExpiredSamples();

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT sample_saved_at IS NOT NULL FROM label_scans WHERE id = ?::uuid",
                                Boolean.class,
                                expired))
                .isTrue();
    }
}

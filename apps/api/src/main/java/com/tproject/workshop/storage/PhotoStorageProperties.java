package com.tproject.workshop.storage;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.photos.storage.*}: connection to the S3-compatible bucket of the service order photos.
 * Disabled by default; with {@code enabled=false} the API starts without storage and every photo
 * operation answers {@code photo-storage.unavailable}.
 *
 * <p>{@code access-key} and {@code secret-key} are secrets: in QA/PRD they arrive as files through
 * the configtree import, never as container environment variables. {@link #toString()} never prints
 * them.
 *
 * @param region signing region; {@code auto} suits providers that ignore it
 * @param pathStyle path-style addressing ({@code endpoint/bucket/key}) instead of virtual host
 * @param chunkedEncoding aws-chunked uploads from the SDK (off for providers without support)
 * @param uploadUrlTtl validity of the upload URLs
 * @param downloadUrlTtl validity of the download URLs
 * @param downloadUrlMinRemaining minimum validity left on a returned download URL; the signing
 *     instant is rounded to buckets of {@code downloadUrlTtl - downloadUrlMinRemaining}
 */
@ConfigurationProperties(prefix = "app.photos.storage")
public record PhotoStorageProperties(
        boolean enabled,
        String endpoint,
        String bucket,
        String region,
        Boolean pathStyle,
        Boolean chunkedEncoding,
        ChecksumMode checksumValidation,
        String accessKey,
        String secretKey,
        Duration uploadUrlTtl,
        Duration downloadUrlTtl,
        Duration downloadUrlMinRemaining) {

    public PhotoStorageProperties {
        endpoint = trimToNull(endpoint);
        bucket = trimToNull(bucket);
        region = Optional.ofNullable(trimToNull(region)).orElse("auto");
        pathStyle = Optional.ofNullable(pathStyle).orElse(Boolean.TRUE);
        chunkedEncoding = Optional.ofNullable(chunkedEncoding).orElse(Boolean.FALSE);
        checksumValidation =
                Optional.ofNullable(checksumValidation).orElse(ChecksumMode.WHEN_REQUIRED);
        accessKey = trimToNull(accessKey);
        secretKey = trimToNull(secretKey);
        uploadUrlTtl = Optional.ofNullable(uploadUrlTtl).orElse(Duration.ofMinutes(10));
        downloadUrlTtl = Optional.ofNullable(downloadUrlTtl).orElse(Duration.ofMinutes(15));
        downloadUrlMinRemaining =
                Optional.ofNullable(downloadUrlMinRemaining).orElse(Duration.ofMinutes(5));
    }

    /** Fails fast, naming the missing properties (never their values). */
    void validate() {
        List<String> problems = new ArrayList<>();
        if (endpoint == null) {
            problems.add("endpoint is required");
        } else if (!isHttpUri(endpoint)) {
            problems.add("endpoint must be an http(s) URL");
        }
        if (bucket == null) {
            problems.add("bucket is required");
        }
        if (accessKey == null) {
            problems.add("access-key is required");
        }
        if (secretKey == null) {
            problems.add("secret-key is required");
        }
        if (!isPositiveWholeSeconds(uploadUrlTtl) || !isPositiveWholeSeconds(downloadUrlTtl)) {
            problems.add("upload-url-ttl and download-url-ttl must be positive whole seconds");
        } else if (downloadUrlMinRemaining.isNegative()
                || !isPositiveWholeSeconds(downloadUrlTtl.minus(downloadUrlMinRemaining))) {
            problems.add(
                    "download-url-min-remaining must leave whole seconds below download-url-ttl");
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "Invalid app.photos.storage configuration: " + String.join("; ", problems));
        }
    }

    /** Signing instants of download URLs are rounded down to multiples of this window. */
    Duration downloadSigningWindow() {
        return downloadUrlTtl.minus(downloadUrlMinRemaining);
    }

    @Override
    public String toString() {
        return "PhotoStorageProperties[enabled=%s, endpoint=%s, bucket=%s, region=%s, pathStyle=%s, chunkedEncoding=%s, checksumValidation=%s, accessKey=%s, secretKey=%s, uploadUrlTtl=%s, downloadUrlTtl=%s, downloadUrlMinRemaining=%s]"
                .formatted(
                        enabled,
                        endpoint,
                        bucket,
                        region,
                        pathStyle,
                        chunkedEncoding,
                        checksumValidation,
                        mask(accessKey),
                        mask(secretKey),
                        uploadUrlTtl,
                        downloadUrlTtl,
                        downloadUrlMinRemaining);
    }

    private static String mask(String secret) {
        return secret == null ? "<unset>" : "<set>";
    }

    private static String trimToNull(String value) {
        return Optional.ofNullable(value).map(String::trim).filter(v -> !v.isEmpty()).orElse(null);
    }

    private static boolean isHttpUri(String value) {
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null
                    && ("http".equalsIgnoreCase(uri.getScheme())
                            || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isPositiveWholeSeconds(Duration duration) {
        return duration.isPositive() && duration.toSeconds() > 0 && duration.getNano() == 0;
    }
}

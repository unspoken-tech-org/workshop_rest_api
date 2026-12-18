package com.tproject.workshop.storage;

import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.SdkHttpFullRequest;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4FamilyHttpSigner;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner;
import software.amazon.awssdk.http.auth.spi.signer.HttpSigner;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * {@link PhotoStorage} over any S3-compatible API (AWS SDK for Java v2). Endpoint, bucket, region,
 * addressing style, chunked encoding and checksum behaviour all come from {@link
 * PhotoStorageProperties}; nothing here is provider-specific.
 *
 * <p>URLs are signed with SigV4 in the query string by the SDK signer itself, with the signing
 * clock under our control: uploads sign {@code Content-Type} and {@code Content-Length}; downloads
 * use a rounded signing instant so the same URL comes back while enough validity remains.
 */
public final class S3PhotoStorage implements PhotoStorage, AutoCloseable {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration SOCKET_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration API_CALL_TIMEOUT = Duration.ofSeconds(60);
    private static final String SIGNING_NAME = "s3";
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String CONTENT_LENGTH = "Content-Length";
    private static final String RESPONSE_CONTENT_DISPOSITION = "response-content-disposition";

    private final S3Client client;
    private final PhotoStorageProperties properties;
    private final AwsCredentialsIdentity identity;
    private final AwsV4HttpSigner signer = AwsV4HttpSigner.create();
    private final Clock clock;

    S3PhotoStorage(S3Client client, PhotoStorageProperties properties, Clock clock) {
        this.client = Objects.requireNonNull(client, "client must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.identity =
                AwsCredentialsIdentity.create(properties.accessKey(), properties.secretKey());
    }

    /** Validates the properties and builds the adapter with its own S3 client. */
    public static S3PhotoStorage create(PhotoStorageProperties properties, Clock clock) {
        properties.validate();
        S3Client client =
                S3Client.builder()
                        .endpointOverride(URI.create(properties.endpoint()))
                        .region(Region.of(properties.region()))
                        .credentialsProvider(
                                StaticCredentialsProvider.create(
                                        AwsBasicCredentials.create(
                                                properties.accessKey(), properties.secretKey())))
                        .serviceConfiguration(
                                S3Configuration.builder()
                                        .pathStyleAccessEnabled(properties.pathStyle())
                                        .chunkedEncodingEnabled(properties.chunkedEncoding())
                                        .build())
                        .requestChecksumCalculation(properties.checksumValidation().request())
                        .responseChecksumValidation(properties.checksumValidation().response())
                        .httpClientBuilder(
                                UrlConnectionHttpClient.builder()
                                        .connectionTimeout(CONNECT_TIMEOUT)
                                        .socketTimeout(SOCKET_TIMEOUT))
                        .overrideConfiguration(o -> o.apiCallTimeout(API_CALL_TIMEOUT))
                        .build();
        return new S3PhotoStorage(client, properties, clock);
    }

    @Override
    public PresignedUpload presignPut(String key, String contentType, long contentLength) {
        requireKey(key);
        if (contentType == null || contentType.isBlank() || hasLineBreak(contentType)) {
            throw new IllegalArgumentException("contentType must be a single-line value");
        }
        if (contentLength <= 0) {
            throw new IllegalArgumentException("contentLength must be positive");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(CONTENT_TYPE, contentType);
        headers.put(CONTENT_LENGTH, Long.toString(contentLength));

        Instant signedAt = clock.instant();
        Duration ttl = properties.uploadUrlTtl();
        SdkHttpFullRequest.Builder request = baseRequest(key, SdkHttpMethod.PUT);
        headers.forEach(request::putHeader);
        URI url = sign(request.build(), signedAt, ttl);
        return new PresignedUpload(url, signedAt.plus(ttl), headers);
    }

    @Override
    public PresignedDownload presignGet(String key, Optional<String> contentDisposition) {
        requireKey(key);
        SdkHttpFullRequest.Builder request = baseRequest(key, SdkHttpMethod.GET);
        contentDisposition
                .filter(value -> !value.isBlank())
                .ifPresent(value -> {
                    if (hasLineBreak(value)) {
                        throw new IllegalArgumentException(
                                "contentDisposition must be a single-line value");
                    }
                    request.putRawQueryParameter(RESPONSE_CONTENT_DISPOSITION, value);
                });

        Instant signedAt = roundedDownloadSigningInstant();
        Duration ttl = properties.downloadUrlTtl();
        URI url = sign(request.build(), signedAt, ttl);
        return new PresignedDownload(url, signedAt.plus(ttl));
    }

    @Override
    public Optional<StoredObject> head(String key) {
        requireKey(key);
        try {
            HeadObjectResponse response =
                    client.headObject(b -> b.bucket(properties.bucket()).key(key));
            return Optional.of(new StoredObject(response.contentLength(), response.contentType()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw PhotoStorageUnavailableException.failed("head", e);
        } catch (SdkException e) {
            throw PhotoStorageUnavailableException.failed("head", e);
        }
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        requireKey(key);
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("content must not be empty");
        }
        if (contentType == null || contentType.isBlank() || hasLineBreak(contentType)) {
            throw new IllegalArgumentException("contentType must be a single-line value");
        }
        try {
            client.putObject(
                    b ->
                            b.bucket(properties.bucket())
                                    .key(key)
                                    .contentType(contentType)
                                    .contentLength((long) content.length),
                    RequestBody.fromBytes(content));
        } catch (SdkException e) {
            throw PhotoStorageUnavailableException.failed("put", e);
        }
    }

    @Override
    public void delete(String key) {
        requireKey(key);
        try {
            client.deleteObject(b -> b.bucket(properties.bucket()).key(key));
        } catch (NoSuchKeyException e) {
            // Already gone: deleting is idempotent.
        } catch (S3Exception e) {
            if (e.statusCode() != 404) {
                throw PhotoStorageUnavailableException.failed("delete", e);
            }
        } catch (SdkException e) {
            throw PhotoStorageUnavailableException.failed("delete", e);
        }
    }

    @Override
    public void close() {
        client.close();
    }

    /**
     * Rounds the clock down to a multiple of {@code download-url-ttl - download-url-min-remaining}:
     * inside one window every call signs with the same instant (same URL), and the URL still has at
     * least {@code download-url-min-remaining} of validity when returned.
     */
    private Instant roundedDownloadSigningInstant() {
        long windowSeconds = properties.downloadSigningWindow().toSeconds();
        long nowSeconds = clock.instant().getEpochSecond();
        return Instant.ofEpochSecond(nowSeconds - Math.floorMod(nowSeconds, windowSeconds));
    }

    /** Object URL as the SDK addresses it (endpoint, path-style or virtual host, key encoding). */
    private SdkHttpFullRequest.Builder baseRequest(String key, SdkHttpMethod method) {
        try {
            URI objectUri =
                    client.utilities().getUrl(b -> b.bucket(properties.bucket()).key(key)).toURI();
            return SdkHttpFullRequest.builder().uri(objectUri).method(method);
        } catch (URISyntaxException | SdkException e) {
            throw PhotoStorageUnavailableException.failed("presign", e);
        }
    }

    private URI sign(SdkHttpFullRequest request, Instant signedAt, Duration ttl) {
        try {
            SdkHttpRequest signed =
                    signer.sign(r ->
                                    r.identity(identity)
                                            .request(request)
                                            .putProperty(
                                                    AwsV4FamilyHttpSigner.SERVICE_SIGNING_NAME,
                                                    SIGNING_NAME)
                                            .putProperty(
                                                    AwsV4HttpSigner.REGION_NAME,
                                                    properties.region())
                                            .putProperty(
                                                    AwsV4FamilyHttpSigner.AUTH_LOCATION,
                                                    AwsV4FamilyHttpSigner.AuthLocation.QUERY_STRING)
                                            .putProperty(
                                                    AwsV4FamilyHttpSigner.EXPIRATION_DURATION, ttl)
                                            // S3 signs the path as is and the payload
                                            // travels unsigned (UNSIGNED-PAYLOAD).
                                            .putProperty(
                                                    AwsV4FamilyHttpSigner.DOUBLE_URL_ENCODE, false)
                                            .putProperty(
                                                    AwsV4FamilyHttpSigner.NORMALIZE_PATH, false)
                                            .putProperty(
                                                    AwsV4FamilyHttpSigner.PAYLOAD_SIGNING_ENABLED,
                                                    false)
                                            .putProperty(
                                                    HttpSigner.SIGNING_CLOCK,
                                                    Clock.fixed(signedAt, ZoneOffset.UTC)))
                            .request();
            return signed.getUri();
        } catch (SdkException e) {
            throw PhotoStorageUnavailableException.failed("presign", e);
        }
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank() || key.startsWith("/") || hasLineBreak(key)) {
            throw new IllegalArgumentException("key must be a relative, single-line object key");
        }
    }

    private static boolean hasLineBreak(String value) {
        return value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
    }
}

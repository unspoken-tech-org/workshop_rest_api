package com.tproject.workshop.integration.support;

import java.net.URI;
import java.time.Duration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * S3-compatible server for the photo storage integration tests: Versity S3 Gateway (Apache-2.0) on
 * its POSIX backend. It validates SigV4 query-string signatures, including the signed {@code
 * Content-Length} of presigned uploads and the expiry of presigned URLs. Pinned by version and
 * digest; the same image can run in a docker compose harness ({@code posix /tmp}, port 7070).
 *
 * <p>One container per JVM, started on first use and stopped by Testcontainers (Ryuk).
 */
public final class S3TestServer {

    public static final String IMAGE =
            "versity/versitygw:v1.11.0@sha256:8319a530d08d537426e2f855bae5280709795dc73a3f0c347973ef915d6343c5";
    public static final String ACCESS_KEY = "photos-test-access";
    public static final String SECRET_KEY = "photos-test-secret-0123456789";
    public static final String REGION = "us-east-1";
    private static final int PORT = 7070;

    private static GenericContainer<?> container;

    private S3TestServer() {}

    /** Base URL of the running server (starts it on first call). */
    public static synchronized String endpoint() {
        if (container == null) {
            GenericContainer<?> started =
                    new GenericContainer<>(DockerImageName.parse(IMAGE))
                            .withEnv("ROOT_ACCESS_KEY", ACCESS_KEY)
                            .withEnv("ROOT_SECRET_KEY", SECRET_KEY)
                            .withCommand("posix", "/tmp")
                            .withExposedPorts(PORT)
                            .waitingFor(Wait.forListeningPort())
                            .withStartupTimeout(Duration.ofMinutes(2));
            started.start();
            container = started;
        }
        return "http://" + container.getHost() + ":" + container.getMappedPort(PORT);
    }

    /** Creates a bucket with a plain SDK client (outside the adapter under test). */
    public static void createBucket(String bucket) {
        try (S3Client client = adminClient()) {
            client.createBucket(b -> b.bucket(bucket));
        }
    }

    private static S3Client adminClient() {
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint()))
                .region(Region.of(REGION))
                .forcePathStyle(true)
                .credentialsProvider(
                        StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)))
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
    }
}

package com.tproject.workshop.integration.support;

import io.restassured.builder.RequestSpecBuilder;
import io.restassured.config.LogConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestExecutionListeners.MergeMode;

@Import({TestcontainersConfig.class, WhatsAppTestConfig.class, PhotoStorageTestConfig.class})
@ActiveProfiles("test")
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestExecutionListeners(
        listeners = DatabaseCleanerTestExecutionListener.class,
        mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
public abstract class AbstractIntegrationTest {

    protected static final String TESTS_HOST = "localhost";
    protected static final String PROTOCOL_HTTP = "http://";

    protected static final String API_KEY = TestAuthClient.MOBILE_API_KEY;

    @LocalServerPort protected int port;

    @Autowired protected JdbcTemplate jdbcTemplate;

    protected RequestSpecification SPEC;
    protected TestAuthClient authClient;

    // Lazy-initialized authenticated spec (cached after first use)
    private RequestSpecification cachedAuthenticatedSpec;
    private RequestSpecification cachedServiceAuthenticatedSpec;

    @BeforeEach
    void setUpBaseIntegrationTest() {
        SPEC = createRequestSpecification(port);
        authClient = new TestAuthClient(SPEC);
        cachedAuthenticatedSpec = null;
        cachedServiceAuthenticatedSpec = null;
    }

    protected URI uri(String path) {
        return URI.create(PROTOCOL_HTTP + TESTS_HOST + ":" + port + path);
    }

    protected static RequestSpecification createRequestSpecification(int apiPort) {
        return new RequestSpecBuilder()
                .setContentType(ContentType.JSON)
                .setBaseUri(PROTOCOL_HTTP + TESTS_HOST + ":" + apiPort)
                .setConfig(loggingOnFailureConfig())
                .build();
    }

    /**
     * Returns a RequestSpecification with JWT authentication using the default API Key (ADMIN).
     *
     * @return RequestSpecification with JWT authentication
     */
    protected RequestSpecification getAuthenticatedSpec() {
        if (cachedAuthenticatedSpec == null) {
            String token = authClient.getAccessToken(API_KEY);
            cachedAuthenticatedSpec = buildAuthenticatedSpec(token);
        }
        return cachedAuthenticatedSpec;
    }

    /**
     * Returns a RequestSpecification with JWT authentication using a SERVICE role API Key.
     *
     * @return RequestSpecification with JWT authentication
     */
    protected RequestSpecification getServiceAuthenticatedSpec() {
        if (cachedServiceAuthenticatedSpec == null) {
            String token = authClient.getAccessToken(TestAuthClient.SERVICE_API_KEY);
            cachedServiceAuthenticatedSpec = buildAuthenticatedSpec(token);
        }
        return cachedServiceAuthenticatedSpec;
    }

    private RequestSpecification buildAuthenticatedSpec(String token) {
        return new RequestSpecBuilder()
                .setContentType(ContentType.JSON)
                .setBaseUri(PROTOCOL_HTTP + TESTS_HOST + ":" + port)
                .setConfig(loggingOnFailureConfig())
                .addHeader("Authorization", "Bearer " + token)
                .build();
    }

    private static RestAssuredConfig loggingOnFailureConfig() {
        return RestAssuredConfig.config()
                .logConfig(
                        LogConfig.logConfig().enableLoggingOfRequestAndResponseIfValidationFails());
    }
}

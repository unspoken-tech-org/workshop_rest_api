package com.tproject.workshop.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.integration.support.TestClock;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class PhotoStorageConfigTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(TestSupport.class, PhotoStorageConfig.class);

    @Test
    void shouldUseUnconfiguredStorage_whenStorageIsDisabledByDefault() {
        runner.run(context ->
                assertThat(context)
                        .hasNotFailed()
                        .getBean(PhotoStorage.class)
                        .isInstanceOf(UnconfiguredPhotoStorage.class));
    }

    @Test
    void shouldUseS3Adapter_whenStorageIsEnabledAndComplete() {
        runner.withPropertyValues(
                        "app.photos.storage.enabled=true",
                        "app.photos.storage.endpoint=https://storage.example.test",
                        "app.photos.storage.bucket=photos",
                        "app.photos.storage.access-key=access-value",
                        "app.photos.storage.secret-key=secret-value",
                        "app.photos.storage.checksum-validation=when-supported")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PhotoStorage.class))
                            .isInstanceOf(S3PhotoStorage.class);
                    assertThat(context.getBean(PhotoStorageProperties.class).checksumValidation())
                            .isEqualTo(ChecksumMode.WHEN_SUPPORTED);
                });
    }

    @Test
    void shouldFailStartup_whenStorageIsEnabledWithoutCredentials() {
        runner.withPropertyValues(
                        "app.photos.storage.enabled=true",
                        "app.photos.storage.endpoint=https://storage.example.test",
                        "app.photos.storage.bucket=photos")
                .run(context ->
                        assertThat(context)
                                .hasFailed()
                                .getFailure()
                                .rootCause()
                                .hasMessageContaining("access-key is required"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PhotoStorageProperties.class)
    static class TestSupport {

        @Bean
        Clock clock() {
            return TestClock.FIXED;
        }
    }
}

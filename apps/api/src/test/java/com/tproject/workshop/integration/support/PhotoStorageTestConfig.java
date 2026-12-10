package com.tproject.workshop.integration.support;

import com.tproject.workshop.storage.PhotoStorage;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Wraps the configured photo storage in the single integration-test context, so photo tests can
 * point it at the S3 test server without a second Spring context.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PhotoStorageTestConfig {

    @Bean
    @Primary
    SwitchablePhotoStorage switchablePhotoStorage(
            @Qualifier("photoStorage") PhotoStorage configured, Clock clock) {
        return new SwitchablePhotoStorage(configured, clock);
    }
}

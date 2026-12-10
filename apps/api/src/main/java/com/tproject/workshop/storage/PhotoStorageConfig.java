package com.tproject.workshop.storage;

import java.time.Clock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the {@link PhotoStorage}: the S3-compatible adapter when {@code
 * app.photos.storage.enabled=true}, otherwise {@link UnconfiguredPhotoStorage}. An enabled storage
 * with incomplete configuration fails the startup.
 */
@Slf4j
@Configuration
public class PhotoStorageConfig {

    @Bean
    PhotoStorage photoStorage(PhotoStorageProperties properties, Clock clock) {
        if (!properties.enabled()) {
            log.info("Photo storage disabled (app.photos.storage.enabled=false)");
            return new UnconfiguredPhotoStorage();
        }
        S3PhotoStorage storage = S3PhotoStorage.create(properties, clock);
        log.info(
                "Photo storage enabled (bucket={}, region={}, pathStyle={})",
                properties.bucket(),
                properties.region(),
                properties.pathStyle());
        return storage;
    }
}

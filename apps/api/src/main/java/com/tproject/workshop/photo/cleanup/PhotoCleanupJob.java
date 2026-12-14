package com.tproject.workshop.photo.cleanup;

import com.tproject.workshop.config.TimeConfig;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily trigger of {@link PhotoCleanupService} ({@code app.photos.cleanup.cron}, workshop zone).
 * The cron {@code -} disables it (tests).
 */
@Component
@RequiredArgsConstructor
public class PhotoCleanupJob {

    private static final Logger LOG = LoggerFactory.getLogger(PhotoCleanupJob.class);

    private final PhotoCleanupService service;

    @Scheduled(cron = "${app.photos.cleanup.cron:0 30 3 * * *}", zone = TimeConfig.WORKSHOP_ZONE_ID)
    public void cleanup() {
        try {
            service.run();
        } catch (RuntimeException e) {
            LOG.warn("Photo cleanup aborted ({}); next run retries", e.getClass().getSimpleName());
        }
    }
}

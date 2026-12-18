package com.tproject.workshop.labelscan;

import com.tproject.workshop.config.TimeConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily trigger of {@link LabelScanRetentionService} ({@code app.label-scan.retention.cron},
 * workshop zone). The cron {@code -} disables it (tests).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LabelScanRetentionJob {

    private final LabelScanRetentionService service;

    @Scheduled(
            cron = "${app.label-scan.retention.cron:0 45 3 * * *}",
            zone = TimeConfig.WORKSHOP_ZONE_ID)
    public void purge() {
        try {
            service.run();
        } catch (RuntimeException e) {
            log.warn(
                    "Label scan retention aborted ({}); next run retries",
                    e.getClass().getSimpleName());
        }
    }
}

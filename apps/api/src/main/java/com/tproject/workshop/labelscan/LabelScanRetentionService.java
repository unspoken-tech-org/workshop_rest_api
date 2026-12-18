package com.tproject.workshop.labelscan;

import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.ExpiredSample;
import com.tproject.workshop.storage.PhotoStorage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Retention of A1 (contract §3 and §4.5): label scans live 12 months; samples expire 90 days after
 * being saved. The sample object is deleted first (missing = success) and only then are the {@code
 * sample_*} columns cleared; a storage failure keeps the columns so the next run retries.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabelScanRetentionService {

    static final int SAMPLE_BATCH = 200;

    private final LabelScanRepositoryJdbc repository;
    private final PhotoStorage photoStorage;
    private final LabelScanMetrics metrics;
    private final Clock clock;

    public void run() {
        purgeExpiredSamples();
        purgeOldScans();
    }

    public int purgeOldScans() {
        Instant cutoff = clock.instant().atOffset(ZoneOffset.UTC).minusMonths(12).toInstant();
        int removed = repository.deleteCreatedBefore(cutoff);
        metrics.retentionRemoved("scan", removed);
        return removed;
    }

    public int purgeExpiredSamples() {
        List<ExpiredSample> expired = repository.findExpiredSamples(clock.instant(), SAMPLE_BATCH);
        int removed = 0;
        for (ExpiredSample sample : expired) {
            try {
                photoStorage.delete(LabelScanService.sampleKey(sample.id(), sample.contentType()));
            } catch (RuntimeException e) {
                metrics.retentionFailed("sample");
                log.warn("Label scan sample retention deferred ({})", e.getClass().getSimpleName());
                continue;
            }
            removed += repository.clearSample(sample.id());
        }
        metrics.retentionRemoved("sample", removed);
        return removed;
    }
}

package com.tproject.workshop.photo.cleanup;

import com.tproject.workshop.config.TimeConfig;
import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.photo.cleanup.PhotoCleanupObservability.Reason;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PhotoStorageProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.LongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Removes photos that are no longer needed (PRD F2 §2.5): pending uploads older than one day and
 * every photo of an order closed (ENTREGUE/DESCARTADO) longer than the retention period ago.
 *
 * <p>Objects go first, then the row: a storage failure keeps the row so the next run retries, and
 * an already missing object counts as removed. The order itself is never touched, so no history is
 * written. Work is paged by id so a large backlog never loads at once and failed rows are skipped
 * within the run instead of being fetched again.
 */
@Service
public class PhotoCleanupService {

    private static final Logger LOG = LoggerFactory.getLogger(PhotoCleanupService.class);

    static final Duration PENDING_TTL = Duration.ofDays(1);
    static final int BATCH_SIZE = 100;

    private final ServiceOrderPhotoRepository repository;
    private final PhotoStorage storage;
    private final boolean storageEnabled;
    private final PhotoCleanupObservability observability;
    private final Clock clock;
    private final int retentionMonths;

    @Autowired
    public PhotoCleanupService(
            ServiceOrderPhotoRepository repository,
            PhotoStorage storage,
            PhotoStorageProperties storageProperties,
            PhotoCleanupObservability observability,
            Clock clock,
            @Value("${app.photos.retention-months:18}") int retentionMonths) {
        this(
                repository,
                storage,
                storageProperties.enabled(),
                observability,
                clock,
                retentionMonths);
    }

    public PhotoCleanupService(
            ServiceOrderPhotoRepository repository,
            PhotoStorage storage,
            boolean storageEnabled,
            PhotoCleanupObservability observability,
            Clock clock,
            int retentionMonths) {
        this.repository = repository;
        this.storage = storage;
        this.storageEnabled = storageEnabled;
        this.observability = observability;
        this.clock = clock;
        this.retentionMonths = retentionMonths;
    }

    /** Runs both cleanups; never throws for a single photo. */
    public void run() {
        if (!storageEnabled) {
            LOG.info("Photo cleanup skipped: photo storage disabled");
            return;
        }
        Instant now = clock.instant();
        Instant pendingCutoff = now.minus(PENDING_TTL);
        // closed_at is a timestamp without zone in the workshop's local time.
        LocalDateTime closedCutoff =
                now.atZone(TimeConfig.WORKSHOP_ZONE).minusMonths(retentionMonths).toLocalDateTime();
        Timestamp closedBefore = Timestamp.valueOf(closedCutoff);

        sweep(
                Reason.PENDING_EXPIRED,
                afterId ->
                        repository.findByStatusAndCreatedAtBeforeAndIdGreaterThanOrderByIdAsc(
                                PhotoStatus.PENDING, pendingCutoff, afterId, firstBatch()));
        sweep(
                Reason.RETENTION,
                afterId ->
                        repository.findOfOrdersClosedBefore(closedBefore, afterId, firstBatch()));
    }

    private static Pageable firstBatch() {
        return PageRequest.of(0, BATCH_SIZE);
    }

    private void sweep(Reason reason, LongFunction<List<ServiceOrderPhoto>> nextBatch) {
        int removed = 0;
        int failed = 0;
        long afterId = 0;
        List<ServiceOrderPhoto> batch;
        do {
            batch = nextBatch.apply(afterId);
            for (ServiceOrderPhoto photo : batch) {
                afterId = photo.getId();
                if (remove(photo, reason)) {
                    removed++;
                } else {
                    failed++;
                }
            }
        } while (batch.size() == BATCH_SIZE);
        if (removed > 0 || failed > 0) {
            LOG.info("Photo cleanup ({}): {} removed, {} failed", reason.value(), removed, failed);
        }
    }

    private boolean remove(ServiceOrderPhoto photo, Reason reason) {
        try {
            storage.delete(photo.getStorageKey());
            storage.delete(photo.getThumbnailKey());
        } catch (RuntimeException e) {
            LOG.warn(
                    "Photo cleanup ({}): storage failed for photo id={} ({}); row kept",
                    reason.value(),
                    photo.getId(),
                    e.getClass().getSimpleName());
            observability.failed(reason);
            return false;
        }
        repository.deleteById(photo.getId());
        observability.removed(reason);
        return true;
    }
}

package com.tproject.workshop.photo.cleanup;

import com.tproject.workshop.config.TimeConfig;
import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.photo.cleanup.PhotoCleanupObservability.Reason;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PhotoStorageProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Removes photos that are no longer needed (PRD F2 §2.5): pending uploads older than one day and
 * every photo of an order closed (ENTREGUE/DESCARTADO) longer than the retention period ago.
 *
 * <p>Candidates are read in batches paged by id; each one is then handled in its own transaction
 * that locks the order row ({@link ServiceOrderRepository#lockStatusById}, the same lock taken by
 * the photo confirm) and re-checks eligibility, so a photo confirmed or an order reopened in
 * between is skipped. Objects go first, then the row: any failure (storage or database) keeps the
 * row, is counted and the run continues; the next run retries. An already missing object counts as
 * removed. The order itself is never modified, so no history is written.
 */
@Service
public class PhotoCleanupService {

    private static final Logger LOG = LoggerFactory.getLogger(PhotoCleanupService.class);

    static final Duration PENDING_TTL = Duration.ofDays(1);
    static final int BATCH_SIZE = 100;
    private static final Set<ServiceOrderStatusEnum> CLOSED =
            Set.of(ServiceOrderStatusEnum.ENTREGUE, ServiceOrderStatusEnum.DESCARTADO);

    private enum Outcome {
        REMOVED,
        SKIPPED
    }

    private final ServiceOrderPhotoRepository repository;
    private final ServiceOrderRepository orderRepository;
    private final TransactionTemplate transaction;
    private final PhotoStorage storage;
    private final boolean storageEnabled;
    private final PhotoCleanupObservability observability;
    private final Clock clock;
    private final int retentionMonths;

    @Autowired
    public PhotoCleanupService(
            ServiceOrderPhotoRepository repository,
            ServiceOrderRepository orderRepository,
            PlatformTransactionManager transactionManager,
            PhotoStorage storage,
            PhotoStorageProperties storageProperties,
            PhotoCleanupObservability observability,
            Clock clock,
            @Value("${app.photos.retention-months:18}") int retentionMonths) {
        this(
                repository,
                orderRepository,
                transactionManager,
                storage,
                storageProperties.enabled(),
                observability,
                clock,
                retentionMonths);
    }

    public PhotoCleanupService(
            ServiceOrderPhotoRepository repository,
            ServiceOrderRepository orderRepository,
            PlatformTransactionManager transactionManager,
            PhotoStorage storage,
            boolean storageEnabled,
            PhotoCleanupObservability observability,
            Clock clock,
            int retentionMonths) {
        this.repository = repository;
        this.orderRepository = orderRepository;
        this.transaction = new TransactionTemplate(transactionManager);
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
        Timestamp closedBefore =
                Timestamp.valueOf(
                        now.atZone(TimeConfig.WORKSHOP_ZONE)
                                .minusMonths(retentionMonths)
                                .toLocalDateTime());

        sweep(
                Reason.PENDING_EXPIRED,
                afterId ->
                        repository.findByStatusAndCreatedAtBeforeAndIdGreaterThanOrderByIdAsc(
                                PhotoStatus.PENDING, pendingCutoff, afterId, firstBatch()),
                photo ->
                        photo.getStatus() == PhotoStatus.PENDING
                                && photo.getCreatedAt().isBefore(pendingCutoff));
        sweep(
                Reason.RETENTION,
                afterId -> repository.findOfOrdersClosedBefore(closedBefore, afterId, firstBatch()),
                photo -> {
                    ServiceOrder order = photo.getServiceOrder();
                    return CLOSED.contains(order.getDeviceStatus())
                            && order.getClosedAt() != null
                            && order.getClosedAt().before(closedBefore);
                });
    }

    private static Pageable firstBatch() {
        return PageRequest.of(0, BATCH_SIZE);
    }

    private void sweep(
            Reason reason,
            LongFunction<List<ServiceOrderPhoto>> nextBatch,
            Predicate<ServiceOrderPhoto> stillEligible) {
        int removed = 0;
        int failed = 0;
        long afterId = 0;
        List<ServiceOrderPhoto> batch;
        do {
            batch = nextBatch.apply(afterId);
            for (ServiceOrderPhoto candidate : batch) {
                long photoId = candidate.getId();
                int orderId = candidate.getServiceOrder().getId();
                afterId = photoId;
                try {
                    Outcome outcome =
                            transaction.execute(
                                    status -> remove(photoId, orderId, reason, stillEligible));
                    if (outcome == Outcome.REMOVED) {
                        observability.removed(reason);
                        removed++;
                    }
                } catch (RuntimeException e) {
                    LOG.warn(
                            "Photo cleanup ({}): failed for photo id={} ({}); row kept",
                            reason.value(),
                            photoId,
                            e.getClass().getSimpleName());
                    observability.failed(reason);
                    failed++;
                }
            }
        } while (batch.size() == BATCH_SIZE);
        if (removed > 0 || failed > 0) {
            LOG.info("Photo cleanup ({}): {} removed, {} failed", reason.value(), removed, failed);
        }
    }

    /** Runs inside the per-photo transaction, holding the order lock. */
    private Outcome remove(
            long photoId, int orderId, Reason reason, Predicate<ServiceOrderPhoto> stillEligible) {
        orderRepository.lockStatusById(orderId);
        Optional<ServiceOrderPhoto> current = repository.findById(photoId);
        if (current.isEmpty() || !stillEligible.test(current.get())) {
            LOG.debug("Photo cleanup ({}): photo id={} skipped", reason.value(), photoId);
            return Outcome.SKIPPED;
        }
        ServiceOrderPhoto photo = current.get();
        storage.delete(photo.getStorageKey());
        storage.delete(photo.getThumbnailKey());
        repository.deleteById(photoId);
        return Outcome.REMOVED;
    }
}

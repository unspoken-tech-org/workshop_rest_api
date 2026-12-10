package com.tproject.workshop.integration.photo;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.photo.cleanup.PhotoCleanupObservability;
import com.tproject.workshop.photo.cleanup.PhotoCleanupService;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PresignedDownload;
import com.tproject.workshop.storage.PresignedUpload;
import com.tproject.workshop.storage.StoredObject;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;

/** WORKS-110: daily photo cleanup against the real schema, with an in-memory storage. */
class PhotoCleanupIT extends AbstractIntegrationTest {

    /** 09:00 in the workshop zone (UTC-3). */
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    private static final LocalDateTime NOW_LOCAL = LocalDateTime.parse("2026-12-10T09:00:00");

    @Autowired private ApplicationContext context;
    @Autowired private ServiceOrderPhotoRepository photoRepository;
    @Autowired private ServiceOrderRepository orderRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private IntegrationFixtures fixtures;
    private int technicianId;
    private int brandModelTypeId;
    private int customerId;
    private final FakeStorage storage = new FakeStorage();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void seed() {
        fixtures = new IntegrationFixtures(jdbcTemplate, context);
        technicianId = fixtures.technician("Tecnico Limpeza", "11999990001");
        brandModelTypeId = fixtures.anyBrandModelType();
        customerId = fixtures.customer("Cliente Limpeza");
    }

    private PhotoCleanupService service(boolean storageEnabled) {
        return service(storageEnabled, photoRepository);
    }

    private PhotoCleanupService service(
            boolean storageEnabled, ServiceOrderPhotoRepository repository) {
        return new PhotoCleanupService(
                repository,
                orderRepository,
                transactionManager,
                storage,
                storageEnabled,
                new PhotoCleanupObservability(meters),
                TestClock.fixed(NOW),
                18);
    }

    private int order(String status, LocalDateTime closedAt) {
        int id = fixtures.device(customerId, brandModelTypeId, technicianId, status);
        jdbcTemplate.update(
                "UPDATE service_orders SET closed_at = ? WHERE id = ?",
                closedAt == null ? null : Timestamp.valueOf(closedAt),
                id);
        return id;
    }

    private long photo(int orderId, String status, Instant createdAt) {
        UUID uuid = UUID.randomUUID();
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO service_order_photos (id_service_order, category, status, photo_uuid,
                    storage_key, thumbnail_key, content_type, size_bytes, thumbnail_size_bytes,
                    width, height, id_technician, created_at)
                VALUES (?, 'ENTRADA', ?, ?, ?, ?, 'image/webp', 1000, 100, 1600, 1200, ?, ?)
                RETURNING id
                """,
                Long.class,
                orderId,
                status,
                uuid,
                "os/" + orderId + "/" + uuid + ".webp",
                "os/" + orderId + "/" + uuid + "_thumb.webp",
                technicianId,
                Timestamp.from(createdAt));
    }

    private String key(long photoId) {
        return jdbcTemplate.queryForObject(
                "SELECT storage_key FROM service_order_photos WHERE id = ?", String.class, photoId);
    }

    private boolean exists(long photoId) {
        return photoRepository.existsById(photoId);
    }

    private double removed(String reason) {
        return count("workshop.photos.cleanup.removed", reason);
    }

    private double failed(String reason) {
        return count("workshop.photos.cleanup.failed", reason);
    }

    private double count(String name, String reason) {
        var counter = meters.find(name).tag("reason", reason).counter();
        return counter == null ? 0 : counter.count();
    }

    private int historyRows() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM service_order_history", Integer.class);
    }

    @Test
    void shouldRemoveExpiredPendingAndKeepRecentOnes() {
        int open = order("EM_ANDAMENTO", null);
        long expired = photo(open, "PENDING", NOW.minus(Duration.ofHours(25)));
        String expiredKey = key(expired);
        long recent = photo(open, "PENDING", NOW.minus(Duration.ofHours(23)));
        long confirmed = photo(open, "CONFIRMED", NOW.minus(Duration.ofDays(400)));
        int historyBefore = historyRows();

        service(true).run();

        assertThat(exists(expired)).isFalse();
        assertThat(exists(recent)).isTrue();
        assertThat(exists(confirmed)).isTrue();
        assertThat(storage.deleted)
                .contains(expiredKey, expiredKey.replace(".webp", "_thumb.webp"));
        assertThat(storage.deleted).hasSize(2);
        assertThat(removed("pending_expired")).isEqualTo(1);
        assertThat(removed("retention")).isZero();
        assertThat(historyRows()).isEqualTo(historyBefore);
    }

    @Test
    void shouldRemoveAllPhotosOfOrdersClosedBeyondRetention() {
        int delivered = order("ENTREGUE", NOW_LOCAL.minusMonths(19));
        int discarded = order("DESCARTADO", NOW_LOCAL.minusMonths(19));
        long deliveredConfirmed = photo(delivered, "CONFIRMED", NOW.minus(Duration.ofDays(600)));
        long deliveredPending = photo(delivered, "PENDING", NOW.minus(Duration.ofHours(1)));
        long discardedConfirmed = photo(discarded, "CONFIRMED", NOW.minus(Duration.ofDays(600)));
        int historyBefore = historyRows();

        service(true).run();

        assertThat(exists(deliveredConfirmed)).isFalse();
        assertThat(exists(deliveredPending)).isFalse();
        assertThat(exists(discardedConfirmed)).isFalse();
        assertThat(storage.deleted).hasSize(6);
        assertThat(removed("retention")).isEqualTo(3);
        assertThat(historyRows()).isEqualTo(historyBefore);
    }

    @Test
    void shouldKeepPhotosOfOrdersNotEligible() {
        int recentlyClosed = order("ENTREGUE", NOW_LOCAL.minusMonths(17));
        int open = order("PRONTO", null);
        // undo-close: status back to the previous one and closed_at cleared
        int reopened = order("EM_ANDAMENTO", null);
        // inconsistent leftover: closed_at set but status open is still not eligible
        int reopenedWithStamp = order("EM_ANDAMENTO", NOW_LOCAL.minusMonths(30));
        Instant old = NOW.minus(Duration.ofDays(900));
        List<Long> kept =
                List.of(
                        photo(recentlyClosed, "CONFIRMED", old),
                        photo(open, "CONFIRMED", old),
                        photo(reopened, "CONFIRMED", old),
                        photo(reopenedWithStamp, "CONFIRMED", old));

        service(true).run();

        assertThat(kept).allMatch(this::exists);
        assertThat(storage.deleted).isEmpty();
        assertThat(removed("retention")).isZero();
    }

    @Test
    void shouldCompareClosedAtInWorkshopLocalTime() {
        // Exactly 18 months ago in local time is the cutoff: one minute either side.
        int justOutside = order("ENTREGUE", NOW_LOCAL.minusMonths(18).minusMinutes(1));
        int justInside = order("ENTREGUE", NOW_LOCAL.minusMonths(18).plusMinutes(1));
        long outside = photo(justOutside, "CONFIRMED", NOW.minus(Duration.ofDays(600)));
        long inside = photo(justInside, "CONFIRMED", NOW.minus(Duration.ofDays(600)));

        service(true).run();

        assertThat(exists(outside)).isFalse();
        assertThat(exists(inside)).isTrue();
    }

    @Test
    void shouldRemoveRowWhenObjectIsAlreadyGone() {
        int open = order("NOVO", null);
        long expired = photo(open, "PENDING", NOW.minus(Duration.ofDays(3)));
        storage.missing.add(key(expired));

        service(true).run();

        assertThat(exists(expired)).isFalse();
        assertThat(removed("pending_expired")).isEqualTo(1);
    }

    @Test
    void shouldKeepRowAndCountFailureWhenStorageFails() {
        int closed = order("ENTREGUE", NOW_LOCAL.minusMonths(20));
        long broken = photo(closed, "CONFIRMED", NOW.minus(Duration.ofDays(700)));
        long fine = photo(closed, "CONFIRMED", NOW.minus(Duration.ofDays(700)));
        storage.failing.add(key(broken));

        service(true).run();

        assertThat(exists(broken)).isTrue();
        assertThat(exists(fine)).isFalse();
        assertThat(failed("retention")).isEqualTo(1);
        assertThat(removed("retention")).isEqualTo(1);

        storage.failing.clear();
        service(true).run();

        assertThat(exists(broken)).isFalse();
        assertThat(removed("retention")).isEqualTo(2);
    }

    /** Delegates to the real repository; tests stub single methods on top of it. */
    private ServiceOrderPhotoRepository delegatingRepository() {
        return Mockito.mock(
                ServiceOrderPhotoRepository.class, AdditionalAnswers.delegatesTo(photoRepository));
    }

    @Test
    void shouldKeepRowCountFailureAndContinueWhenRowDeleteFails() {
        int closed = order("ENTREGUE", NOW_LOCAL.minusMonths(20));
        long broken = photo(closed, "CONFIRMED", NOW.minus(Duration.ofDays(700)));
        long fine = photo(closed, "CONFIRMED", NOW.minus(Duration.ofDays(700)));
        ServiceOrderPhotoRepository repository = delegatingRepository();
        Mockito.doThrow(new QueryTimeoutException("db timeout"))
                .when(repository)
                .deleteById(broken);

        service(true, repository).run();

        assertThat(exists(broken)).isTrue();
        assertThat(exists(fine)).isFalse();
        assertThat(failed("retention")).isEqualTo(1);
        assertThat(removed("retention")).isEqualTo(1);
    }

    @Test
    void shouldSkipPendingConfirmedAfterTheBatchRead() {
        int open = order("EM_ANDAMENTO", null);
        long confirmedMeanwhile = photo(open, "PENDING", NOW.minus(Duration.ofDays(2)));
        long expired = photo(open, "PENDING", NOW.minus(Duration.ofDays(2)));
        ServiceOrderPhotoRepository repository = delegatingRepository();
        Mockito.doAnswer(
                        invocation -> {
                            Object batch =
                                    photoRepository
                                            .findByStatusAndCreatedAtBeforeAndIdGreaterThanOrderByIdAsc(
                                                    invocation.getArgument(0),
                                                    invocation.getArgument(1),
                                                    invocation.getArgument(2),
                                                    invocation.getArgument(3));
                            jdbcTemplate.update(
                                    "UPDATE service_order_photos SET status = 'CONFIRMED',"
                                            + " confirmed_at = now() WHERE id = ?",
                                    confirmedMeanwhile);
                            return batch;
                        })
                .when(repository)
                .findByStatusAndCreatedAtBeforeAndIdGreaterThanOrderByIdAsc(
                        Mockito.any(), Mockito.any(), Mockito.anyLong(), Mockito.any());

        service(true, repository).run();

        assertThat(exists(confirmedMeanwhile)).isTrue();
        assertThat(exists(expired)).isFalse();
        assertThat(removed("pending_expired")).isEqualTo(1);
        assertThat(failed("pending_expired")).isZero();
    }

    @Test
    void shouldSkipRetentionWhenOrderIsReopenedAfterTheBatchRead() {
        int closed = order("ENTREGUE", NOW_LOCAL.minusMonths(20));
        long kept = photo(closed, "CONFIRMED", NOW.minus(Duration.ofDays(700)));
        ServiceOrderPhotoRepository repository = delegatingRepository();
        Mockito.doAnswer(
                        invocation -> {
                            Object batch =
                                    photoRepository.findOfOrdersClosedBefore(
                                            invocation.getArgument(0),
                                            invocation.getArgument(1),
                                            invocation.getArgument(2));
                            jdbcTemplate.update(
                                    "UPDATE service_orders SET device_status = 'PRONTO',"
                                            + " closed_at = NULL WHERE id = ?",
                                    closed);
                            return batch;
                        })
                .when(repository)
                .findOfOrdersClosedBefore(Mockito.any(), Mockito.anyLong(), Mockito.any());

        service(true, repository).run();

        assertThat(exists(kept)).isTrue();
        assertThat(storage.deleted).isEmpty();
        assertThat(removed("retention")).isZero();
    }

    @Test
    void shouldProcessBacklogLargerThanOneBatch() {
        int open = order("NOVO", null);
        for (int i = 0; i < 205; i++) {
            photo(open, "PENDING", NOW.minus(Duration.ofDays(2)));
        }

        service(true).run();

        assertThat(photoRepository.count()).isZero();
        assertThat(removed("pending_expired")).isEqualTo(205);
    }

    @Test
    void shouldDoNothingWhenStorageIsDisabled() {
        int open = order("NOVO", null);
        int closed = order("DESCARTADO", NOW_LOCAL.minusMonths(24));
        long pending = photo(open, "PENDING", NOW.minus(Duration.ofDays(5)));
        long retained = photo(closed, "CONFIRMED", NOW.minus(Duration.ofDays(800)));

        service(false).run();

        assertThat(exists(pending)).isTrue();
        assertThat(exists(retained)).isTrue();
        assertThat(storage.deleted).isEmpty();
        assertThat(meters.getMeters()).isEmpty();
    }

    /** In-memory storage: records deletes; listed keys are missing (no-op) or fail. */
    private static final class FakeStorage implements PhotoStorage {
        final List<String> deleted = new ArrayList<>();
        final Set<String> missing = new HashSet<>();
        final Set<String> failing = new HashSet<>();

        @Override
        public PresignedUpload presignPut(String key, String contentType, long contentLength) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PresignedDownload presignGet(String key, Optional<String> contentDisposition) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StoredObject> head(String key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(String key) {
            if (failing.contains(key)) {
                throw PhotoStorageUnavailableException.failed("delete", new RuntimeException());
            }
            if (!missing.contains(key)) {
                deleted.add(key);
            }
        }
    }
}

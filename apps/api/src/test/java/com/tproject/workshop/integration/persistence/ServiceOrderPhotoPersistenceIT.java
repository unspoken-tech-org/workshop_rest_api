package com.tproject.workshop.integration.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;

/** WORKS-105: V27 constraints on service_order_photos, history author and repository queries. */
class ServiceOrderPhotoPersistenceIT extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Autowired private ApplicationContext context;
    @Autowired private ServiceOrderPhotoRepository photoRepository;

    private int orderId;
    private int technicianId;

    @BeforeEach
    void seedOrder() {
        IntegrationFixtures fixtures = new IntegrationFixtures(jdbcTemplate, context);
        technicianId = fixtures.technician("Tecnico Foto", "11999990000");
        orderId =
                fixtures.device(
                        fixtures.customer("Cliente Foto"),
                        fixtures.anyBrandModelType(),
                        technicianId,
                        "NOVO");
    }

    private void insertPhoto(
            String category,
            String status,
            UUID uuid,
            String contentType,
            int size,
            int thumbSize,
            Instant createdAt) {
        jdbcTemplate.update(
                """
                INSERT INTO service_order_photos (id_service_order, category, status, photo_uuid,
                    storage_key, thumbnail_key, content_type, size_bytes, thumbnail_size_bytes,
                    width, height, id_technician, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1600, 1200, ?, ?)
                """,
                orderId,
                category,
                status,
                uuid,
                "os/" + orderId + "/" + uuid + ".webp",
                "os/" + orderId + "/" + uuid + "_thumb.webp",
                contentType,
                size,
                thumbSize,
                technicianId,
                Timestamp.from(createdAt));
    }

    private void insertValid(String status, Instant createdAt) {
        insertPhoto("ENTRADA", status, UUID.randomUUID(), "image/webp", 1000, 100, createdAt);
    }

    @Test
    void shouldRejectInvalidCategory() {
        assertThatThrownBy(() ->
                        insertPhoto(
                                "OUTRA",
                                "PENDING",
                                UUID.randomUUID(),
                                "image/webp",
                                1000,
                                100,
                                NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRejectInvalidStatus() {
        assertThatThrownBy(() ->
                        insertPhoto(
                                "ENTRADA",
                                "DELETED",
                                UUID.randomUUID(),
                                "image/webp",
                                1000,
                                100,
                                NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRejectInvalidContentType() {
        assertThatThrownBy(() ->
                        insertPhoto(
                                "ENTRADA",
                                "PENDING",
                                UUID.randomUUID(),
                                "image/png",
                                1000,
                                100,
                                NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRejectOversizedPhotoAndThumbnail() {
        assertThatThrownBy(() ->
                        insertPhoto(
                                "ENTRADA",
                                "PENDING",
                                UUID.randomUUID(),
                                "image/webp",
                                2097153,
                                100,
                                NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() ->
                        insertPhoto(
                                "ENTRADA",
                                "PENDING",
                                UUID.randomUUID(),
                                "image/webp",
                                1000,
                                204801,
                                NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldAcceptSizesAtTheLimit() {
        insertPhoto("PRONTO", "CONFIRMED", UUID.randomUUID(), "image/jpeg", 2097152, 204800, NOW);

        assertThat(photoRepository.count()).isEqualTo(1);
    }

    @Test
    void shouldRejectDuplicatePhotoUuid() {
        UUID uuid = UUID.randomUUID();
        insertPhoto("ENTRADA", "PENDING", uuid, "image/webp", 1000, 100, NOW);

        assertThatThrownBy(
                        () -> insertPhoto("DEFEITO", "PENDING", uuid, "image/webp", 1000, 100, NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldDeletePhotos_whenServiceOrderIsDeleted() {
        insertValid("CONFIRMED", NOW);
        jdbcTemplate.update("DELETE FROM payments WHERE id_service_order = ?", orderId);
        jdbcTemplate.update(
                "DELETE FROM service_order_history WHERE id_service_order = ?", orderId);

        jdbcTemplate.update("DELETE FROM service_orders WHERE id = ?", orderId);

        assertThat(photoRepository.count()).isZero();
    }

    @Test
    void shouldKeepTechnicianOptionalOnHistory() {
        jdbcTemplate.update(
                "INSERT INTO service_order_history (id_service_order, field_name, old_value, new_value, history_date) "
                        + "VALUES (?, 'urgency', 'false', 'true', CURRENT_TIMESTAMP)",
                orderId);
        jdbcTemplate.update(
                "INSERT INTO service_order_history (id_service_order, field_name, old_value, new_value, history_date, id_technician) "
                        + "VALUES (?, 'photo_deleted', 'ENTRADA', ?, CURRENT_TIMESTAMP, ?)",
                orderId,
                UUID.randomUUID().toString(),
                technicianId);

        assertThat(
                        jdbcTemplate.queryForList(
                                "SELECT id_technician FROM service_order_history WHERE id_service_order = ? ORDER BY id",
                                Integer.class,
                                orderId))
                .containsExactly(null, technicianId);
    }

    @Test
    void shouldCountConfirmedAndUnexpiredPending() {
        Instant cutoff = NOW.minus(1, ChronoUnit.HOURS);
        insertValid("CONFIRMED", NOW.minus(30, ChronoUnit.DAYS));
        insertValid("CONFIRMED", NOW);
        insertValid("PENDING", NOW.minus(10, ChronoUnit.MINUTES));
        insertValid("PENDING", NOW.minus(2, ChronoUnit.HOURS));

        assertThat(photoRepository.countConfirmedAndPendingCreatedAfter(orderId, cutoff))
                .isEqualTo(3);
        assertThat(photoRepository.findByStatusAndCreatedAtBefore(PhotoStatus.PENDING, cutoff))
                .hasSize(1);
        assertThat(
                        photoRepository.findByServiceOrderIdAndStatusOrderByCreatedAtAscIdAsc(
                                orderId, PhotoStatus.CONFIRMED))
                .hasSize(2);
        Long anyId = photoRepository.findAll().get(0).getId();
        assertThat(photoRepository.findByIdAndServiceOrderId(anyId, orderId)).isPresent();
        assertThat(photoRepository.findByIdAndServiceOrderId(anyId, orderId + 1)).isEmpty();
    }
}

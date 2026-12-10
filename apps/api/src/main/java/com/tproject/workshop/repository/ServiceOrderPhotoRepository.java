package com.tproject.workshop.repository;

import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.model.ServiceOrderPhoto;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceOrderPhotoRepository extends JpaRepository<ServiceOrderPhoto, Long> {

    /** Photos that count against the per-order limit: confirmed ones plus unexpired pending. */
    @Query(
            """
            SELECT COUNT(p) FROM ServiceOrderPhoto p
            WHERE p.serviceOrder.id = :serviceOrderId
              AND (p.status = com.tproject.workshop.enums.PhotoStatus.CONFIRMED
                   OR (p.status = com.tproject.workshop.enums.PhotoStatus.PENDING
                       AND p.createdAt > :pendingCreatedAfter))
            """)
    long countConfirmedAndPendingCreatedAfter(
            @Param("serviceOrderId") Integer serviceOrderId,
            @Param("pendingCreatedAfter") Instant pendingCreatedAfter);

    /** Photos of the order with the status, ordered as the per-category numbering expects. */
    List<ServiceOrderPhoto> findByServiceOrderIdAndStatusOrderByCreatedAtAscIdAsc(
            Integer serviceOrderId, PhotoStatus status);

    List<ServiceOrderPhoto> findByStatusAndCreatedAtBefore(
            PhotoStatus status, Instant createdBefore);

    Optional<ServiceOrderPhoto> findByIdAndServiceOrderId(Long id, Integer serviceOrderId);

    /** Cleanup batch of expired pending photos, paged by id. */
    List<ServiceOrderPhoto> findByStatusAndCreatedAtBeforeAndIdGreaterThanOrderByIdAsc(
            PhotoStatus status, Instant createdBefore, long afterId, Pageable page);

    /**
     * Cleanup batch of photos of orders closed (ENTREGUE/DESCARTADO) before {@code closedBefore},
     * paged by id. {@code closed_at} is a local workshop timestamp; reopened orders have it null.
     */
    @Query(
            """
            SELECT p FROM ServiceOrderPhoto p
            WHERE p.id > :afterId
              AND p.serviceOrder.deviceStatus IN (
                    com.tproject.workshop.enums.ServiceOrderStatusEnum.ENTREGUE,
                    com.tproject.workshop.enums.ServiceOrderStatusEnum.DESCARTADO)
              AND p.serviceOrder.closedAt < :closedBefore
            ORDER BY p.id
            """)
    List<ServiceOrderPhoto> findOfOrdersClosedBefore(
            @Param("closedBefore") Timestamp closedBefore,
            @Param("afterId") long afterId,
            Pageable page);
}

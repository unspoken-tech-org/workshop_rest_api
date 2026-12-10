package com.tproject.workshop.repository;

import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.model.ServiceOrderPhoto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    List<ServiceOrderPhoto> findByServiceOrderIdAndStatusOrderByCreatedAtAsc(
            Integer serviceOrderId, PhotoStatus status);

    /** Photos of the order with the status, ordered as the per-category numbering expects. */
    List<ServiceOrderPhoto> findByServiceOrderIdAndStatusOrderByCreatedAtAscIdAsc(
            Integer serviceOrderId, PhotoStatus status);

    List<ServiceOrderPhoto> findByStatusAndCreatedAtBefore(
            PhotoStatus status, Instant createdBefore);

    Optional<ServiceOrderPhoto> findByIdAndServiceOrderId(Long id, Integer serviceOrderId);
}

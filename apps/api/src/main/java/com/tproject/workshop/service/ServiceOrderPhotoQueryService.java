package com.tproject.workshop.service;

import com.tproject.workshop.config.TimeConfig;
import com.tproject.workshop.dto.photo.PhotoDeletionResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoListResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.enums.ServiceOrderHistoryFieldEnum;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.model.ServiceOrderHistory;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Listing of the photos of a service order (F2) with an ETag. The ETag covers the ids and status of
 * the confirmed photos and the ids of the {@code PHOTO_DELETED} history rows, never the presigned
 * URLs (they change with the signing window), so a client revalidating with {@code If-None-Match}
 * gets 304 until a photo is confirmed or deleted.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ServiceOrderPhotoQueryService {

    private final ServiceOrderRepository serviceOrderRepository;
    private final ServiceOrderPhotoRepository photoRepository;
    private final ServiceOrderPhotoItemMapper itemMapper;
    private final EntityManager entityManager;

    /** Result of a listing: {@code body} is null when the client's ETag still matches. */
    public record PhotoListing(String etag, ServiceOrderPhotoListResponse body) {
        public boolean notModified() {
            return body == null;
        }
    }

    public PhotoListing list(int orderId, String ifNoneMatch) {
        if (!serviceOrderRepository.existsById(orderId)) {
            throw NotFoundException.of("OS", orderId);
        }
        List<ServiceOrderPhoto> confirmed =
                photoRepository.findByServiceOrderIdAndStatusOrderByCreatedAtAscIdAsc(
                        orderId, PhotoStatus.CONFIRMED);
        List<ServiceOrderHistory> deletions = deletions(orderId);
        String etag = etag(confirmed, deletions);
        if (matches(ifNoneMatch, etag)) {
            return new PhotoListing(etag, null);
        }
        // The mapper numbers inside each category by createdAt; a stable sort keeps that order.
        List<ServiceOrderPhotoResponse> items =
                itemMapper.toItems(orderId, confirmed).stream()
                        .sorted(Comparator.comparing(ServiceOrderPhotoResponse::category))
                        .toList();
        return new PhotoListing(
                etag,
                new ServiceOrderPhotoListResponse(
                        items.size(),
                        ServiceOrderPhotoService.MAX_PHOTOS,
                        items,
                        deletions.stream()
                                .map(ServiceOrderPhotoQueryService::toDeletion)
                                .toList()));
    }

    private List<ServiceOrderHistory> deletions(int orderId) {
        return entityManager
                .createQuery(
                        """
                        SELECT h FROM ServiceOrderHistory h LEFT JOIN FETCH h.technician
                        WHERE h.device.id = :orderId AND h.fieldName = :field
                        ORDER BY h.historyDate DESC, h.id DESC
                        """,
                        ServiceOrderHistory.class)
                .setParameter("orderId", orderId)
                .setParameter("field", ServiceOrderHistoryFieldEnum.PHOTO_DELETED.getField())
                .getResultList();
    }

    // history_date is a local workshop timestamp (timestamp without time zone).
    private static PhotoDeletionResponse toDeletion(ServiceOrderHistory row) {
        Technician technician = row.getTechnician();
        return new PhotoDeletionResponse(
                row.getOldValue(),
                technician == null
                        ? null
                        : new ServiceOrderPhotoResponse.Technician(
                                technician.getId(), technician.getName()),
                row.getHistoryDate().atZone(TimeConfig.WORKSHOP_ZONE).toInstant());
    }

    static String etag(List<ServiceOrderPhoto> confirmed, List<ServiceOrderHistory> deletions) {
        StringBuilder source = new StringBuilder("p");
        confirmed.stream()
                .sorted(Comparator.comparing(ServiceOrderPhoto::getId))
                .forEach(photo ->
                        source.append(':')
                                .append(photo.getId())
                                .append('-')
                                .append(photo.getStatus()));
        source.append("|d");
        deletions.stream()
                .map(ServiceOrderHistory::getId)
                .sorted()
                .forEach(id -> source.append(':').append(id));
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(source.toString().getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(digest, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** {@code If-None-Match}: {@code *} or a comma-separated list, weak comparison. */
    static boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        return Arrays.stream(ifNoneMatch.split(","))
                .map(String::trim)
                .map(tag -> tag.startsWith("W/") ? tag.substring(2) : tag)
                .anyMatch(tag -> tag.equals("*") || tag.equals(etag));
    }
}

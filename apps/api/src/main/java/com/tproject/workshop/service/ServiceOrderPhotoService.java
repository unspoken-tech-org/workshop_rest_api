package com.tproject.workshop.service;

import com.tproject.workshop.dto.photo.PhotoUploadIntentRequest;
import com.tproject.workshop.dto.photo.PhotoUploadIntentResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.enums.ServiceOrderHistoryFieldEnum;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.exception.ServiceOrderPhotoException;
import com.tproject.workshop.model.ServiceOrderHistory;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.repository.TechnicianRepository;
import com.tproject.workshop.storage.PhotoKeys;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PresignedUpload;
import com.tproject.workshop.storage.StoredObject;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Photos of a service order (F2). An upload is two steps: the intent creates a {@code PENDING} row
 * and returns presigned PUTs (full size and thumbnail); the confirmation checks both objects in the
 * storage and turns the row {@code CONFIRMED}.
 *
 * <p>At most {@value #MAX_PHOTOS} photos per order count at a time: the confirmed ones plus the
 * pending ones created less than {@link #PENDING_WINDOW} ago. The count and the write run in one
 * transaction holding {@code SELECT ... FOR UPDATE} on the order row, so concurrent intents of the
 * same order are serialized and never exceed the limit.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ServiceOrderPhotoService {

    public static final int MAX_PHOTOS = 8;

    /** A pending photo older than this no longer counts against the limit. */
    public static final Duration PENDING_WINDOW = Duration.ofMinutes(10);

    private final ServiceOrderRepository serviceOrderRepository;
    private final ServiceOrderPhotoRepository photoRepository;
    private final TechnicianRepository technicianRepository;
    private final ServiceOrderPhotoItemMapper itemMapper;
    private final PhotoStorage photoStorage;
    private final Clock clock;
    private final EntityManager entityManager;

    /**
     * Creates a pending photo and signs its two uploads. A storage failure rolls the row back (HTTP
     * 502), so no pending photo is left behind.
     */
    public PhotoUploadIntentResponse createUploadIntent(
            int orderId, PhotoUploadIntentRequest request) {
        ServiceOrderStatusEnum status = lockOrder(orderId);
        if (status.isClosed()) {
            throw ServiceOrderConflictException.closed(orderId);
        }
        Technician technician =
                technicianRepository
                        .findById(request.technicianId())
                        .orElseThrow(() ->
                                ServiceOrderPhotoException.technicianNotFound(
                                        request.technicianId()));
        Instant now = now();
        requireBelowLimit(orderId, now);

        UUID photoUuid = UUID.randomUUID();
        ServiceOrderPhoto photo = new ServiceOrderPhoto();
        photo.setServiceOrder(serviceOrderRepository.getReferenceById(orderId));
        photo.setCategory(request.photoCategory());
        photo.setStatus(PhotoStatus.PENDING);
        photo.setPhotoUuid(photoUuid);
        photo.setStorageKey(PhotoKeys.original(orderId, photoUuid, request.contentType()));
        photo.setThumbnailKey(PhotoKeys.thumbnail(orderId, photoUuid, request.contentType()));
        photo.setContentType(request.contentType());
        photo.setSizeBytes(Math.toIntExact(request.sizeBytes()));
        photo.setThumbnailSizeBytes(Math.toIntExact(request.thumbnailSizeBytes()));
        photo.setWidth(request.width());
        photo.setHeight(request.height());
        photo.setTechnician(technician);
        photo.setCreatedAt(now);
        photoRepository.saveAndFlush(photo);

        PresignedUpload upload =
                photoStorage.presignPut(
                        photo.getStorageKey(), photo.getContentType(), photo.getSizeBytes());
        PresignedUpload thumbnailUpload =
                photoStorage.presignPut(
                        photo.getThumbnailKey(),
                        photo.getContentType(),
                        photo.getThumbnailSizeBytes());
        return new PhotoUploadIntentResponse(
                photo.getId(),
                upload.url().toString(),
                thumbnailUpload.url().toString(),
                clientHeaders(upload),
                earliest(upload.expiresAt(), thumbnailUpload.expiresAt()));
    }

    /**
     * Confirms a pending photo after checking that both objects exist with the declared size and
     * content type (otherwise HTTP 422 and the photo stays pending). Confirming again answers the
     * same item. A pending photo that no longer counts against the limit re-checks it (after the
     * upload check, so 422 wins over 409). The photo is re-read under the order lock: deleted
     * meanwhile answers 404, confirmed meanwhile answers the same item. Closing the order does not
     * block the confirmation of an upload started before.
     */
    public ServiceOrderPhotoResponse confirm(int orderId, long photoId) {
        ServiceOrderPhoto checked = findPhoto(orderId, photoId);
        if (checked.getStatus() == PhotoStatus.CONFIRMED) {
            return item(orderId, checked);
        }

        // Storage round trips stay outside the order lock.
        boolean uploaded =
                matches(
                                photoStorage.head(checked.getStorageKey()),
                                checked.getSizeBytes(),
                                checked.getContentType())
                        && matches(
                                photoStorage.head(checked.getThumbnailKey()),
                                checked.getThumbnailSizeBytes(),
                                checked.getContentType());
        if (!uploaded) {
            throw ServiceOrderPhotoException.uploadInvalid(photoId);
        }

        lockOrder(orderId);
        // Re-read under the lock: a concurrent confirm or the cleanup job (which takes the same
        // lock) may have changed or deleted the photo since the first read.
        entityManager.detach(checked);
        ServiceOrderPhoto photo = findPhoto(orderId, photoId);
        if (photo.getStatus() == PhotoStatus.CONFIRMED) {
            return item(orderId, photo);
        }
        Instant now = now();
        // An expired pending is not part of the count, so the re-check excludes this photo.
        if (!counts(photo, now)) {
            requireBelowLimit(orderId, now);
        }
        photo.setStatus(PhotoStatus.CONFIRMED);
        photo.setConfirmedAt(now);
        photoRepository.flush();
        return item(orderId, photo);
    }

    private ServiceOrderPhoto findPhoto(int orderId, long photoId) {
        return photoRepository
                .findByIdAndServiceOrderId(photoId, orderId)
                .orElseThrow(() -> NotFoundException.ofFeminine("Foto", photoId));
    }

    private ServiceOrderPhotoResponse item(int orderId, ServiceOrderPhoto photo) {
        return itemMapper
                .toItems(
                        orderId,
                        photoRepository.findByServiceOrderIdAndStatusOrderByCreatedAtAscIdAsc(
                                orderId, PhotoStatus.CONFIRMED))
                .stream()
                .filter(item -> item.id() == photo.getId())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Confirmed photo not listed"));
    }

    /** Locks the order row until the transaction ends; 404 when it does not exist. */
    private ServiceOrderStatusEnum lockOrder(int orderId) {
        return serviceOrderRepository
                .lockStatusById(orderId)
                .map(ServiceOrderStatusEnum::valueOf)
                .orElseThrow(() -> NotFoundException.of("OS", orderId));
    }

    private void requireBelowLimit(int orderId, Instant now) {
        long counted =
                photoRepository.countConfirmedAndPendingCreatedAfter(
                        orderId, now.minus(PENDING_WINDOW));
        if (counted >= MAX_PHOTOS) {
            throw ServiceOrderPhotoException.limitReached(orderId, MAX_PHOTOS);
        }
    }

    private static boolean counts(ServiceOrderPhoto pending, Instant now) {
        return pending.getCreatedAt().isAfter(now.minus(PENDING_WINDOW));
    }

    private static boolean matches(
            Optional<StoredObject> stored, long declaredSize, String declaredType) {
        return stored.filter(object -> object.contentLength() == declaredSize)
                .filter(object -> declaredType.equalsIgnoreCase(trim(object.contentType())))
                .isPresent();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /** Signed headers the client sets itself; Content-Length comes from the body. */
    private static Map<String, String> clientHeaders(PresignedUpload upload) {
        Map<String, String> headers = new LinkedHashMap<>(upload.headers());
        headers.keySet().removeIf(HttpHeaders.CONTENT_LENGTH::equalsIgnoreCase);
        return headers;
    }

    private static Instant earliest(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    // timestamptz keeps microseconds; truncating keeps the returned value equal to the stored one.
    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Deletes a photo under the order lock: both storage objects first (already missing counts as
     * deleted), then the row. A confirmed photo needs its author and writes {@code photo_deleted}
     * to the order history in the same transaction; a pending one (cancelled upload) writes none. A
     * storage failure answers 502 and keeps the row, so a retry finishes the job. The history row
     * is inserted directly, without loading the order, so its version is not bumped.
     */
    public void delete(int orderId, long photoId, Integer technicianId) {
        lockOrder(orderId);
        ServiceOrderPhoto photo = findPhoto(orderId, photoId);
        boolean confirmed = photo.getStatus() == PhotoStatus.CONFIRMED;
        Technician author = null;
        if (confirmed) {
            if (technicianId == null) {
                throw ServiceOrderPhotoException.technicianRequired();
            }
            author =
                    technicianRepository
                            .findById(technicianId)
                            .orElseThrow(() ->
                                    ServiceOrderPhotoException.technicianNotFound(technicianId));
        }

        photoStorage.delete(photo.getStorageKey());
        photoStorage.delete(photo.getThumbnailKey());

        photoRepository.delete(photo);
        if (confirmed) {
            ServiceOrderHistory history =
                    new ServiceOrderHistory(
                            ServiceOrderHistoryFieldEnum.PHOTO_DELETED.getField(),
                            photo.getCategory().name(),
                            photo.getPhotoUuid().toString(),
                            serviceOrderRepository.getReferenceById(orderId));
            history.setTechnician(author);
            entityManager.persist(history);
        }
        entityManager.flush();
    }
}

package com.tproject.workshop.service;

import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import com.tproject.workshop.enums.PhotoCategory;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.storage.PhotoKeys;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PresignedDownload;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Builds the listing items of the confirmed photos of a service order, with presigned download
 * URLs. The full-size file downloads as {@code OS-{orderId}-{CATEGORY}-{n}.{ext}}, where {@code n}
 * is the 1-based position of the photo inside its category among the confirmed photos of the order,
 * ordered by {@code createdAt} then {@code id}; the thumbnail has no disposition.
 */
@Component
@RequiredArgsConstructor
public class ServiceOrderPhotoItemMapper {

    static final Comparator<ServiceOrderPhoto> LISTING_ORDER =
            Comparator.comparing(ServiceOrderPhoto::getCreatedAt)
                    .thenComparing(ServiceOrderPhoto::getId);

    private final PhotoStorage photoStorage;

    /**
     * Items of all the confirmed photos of the order (in any order; they come back in the listing
     * order). Every confirmed photo must be passed, otherwise the numbering is wrong.
     */
    public List<ServiceOrderPhotoResponse> toItems(
            int serviceOrderId, List<ServiceOrderPhoto> confirmedPhotos) {
        Map<PhotoCategory, Integer> positions = new EnumMap<>(PhotoCategory.class);
        List<ServiceOrderPhotoResponse> items = new ArrayList<>(confirmedPhotos.size());
        confirmedPhotos.stream()
                .sorted(LISTING_ORDER)
                .forEach(photo -> {
                    int position = positions.merge(photo.getCategory(), 1, Integer::sum);
                    items.add(toItem(serviceOrderId, photo, position));
                });
        return items;
    }

    /** Item of one photo given its 1-based position inside its category. */
    public ServiceOrderPhotoResponse toItem(
            int serviceOrderId, ServiceOrderPhoto photo, int positionInCategory) {
        String fileName =
                "OS-%d-%s-%d.%s"
                        .formatted(
                                serviceOrderId,
                                photo.getCategory().name(),
                                positionInCategory,
                                PhotoKeys.extension(photo.getContentType()));
        PresignedDownload download =
                photoStorage.presignGet(
                        photo.getStorageKey(),
                        Optional.of("attachment; filename=\"" + fileName + "\""));
        PresignedDownload thumbnail =
                photoStorage.presignGet(photo.getThumbnailKey(), Optional.empty());
        Technician technician = photo.getTechnician();
        return new ServiceOrderPhotoResponse(
                photo.getId(),
                photo.getCategory(),
                new ServiceOrderPhotoResponse.Technician(technician.getId(), technician.getName()),
                photo.getCreatedAt(),
                photo.getWidth(),
                photo.getHeight(),
                photo.getSizeBytes(),
                download.url().toString(),
                thumbnail.url().toString(),
                min(download, thumbnail));
    }

    // Both URLs share the same rounded signing window; min() only guards a window boundary
    // crossed between the two calls.
    private static Instant min(PresignedDownload a, PresignedDownload b) {
        return a.expiresAt().isBefore(b.expiresAt()) ? a.expiresAt() : b.expiresAt();
    }
}

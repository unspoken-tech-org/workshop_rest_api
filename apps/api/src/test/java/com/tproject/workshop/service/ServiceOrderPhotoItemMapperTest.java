package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import com.tproject.workshop.enums.PhotoCategory;
import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PresignedDownload;
import com.tproject.workshop.storage.PresignedUpload;
import com.tproject.workshop.storage.StoredObject;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ServiceOrderPhotoItemMapperTest {

    private static final Instant NOW = TestClock.DEFAULT_INSTANT;
    private static final Instant EXPIRES = NOW.plusSeconds(900);

    private final ServiceOrderPhotoItemMapper mapper =
            new ServiceOrderPhotoItemMapper(new EchoStorage());

    @Test
    void shouldNumberPhotosPerCategoryByCreationThenId() {
        ServiceOrderPhoto defectLater = photo(3L, PhotoCategory.DEFEITO, NOW.plusSeconds(20));
        ServiceOrderPhoto entry = photo(1L, PhotoCategory.ENTRADA, NOW);
        ServiceOrderPhoto defectTieHigherId = photo(5L, PhotoCategory.DEFEITO, NOW.plusSeconds(10));
        ServiceOrderPhoto defectTieLowerId = photo(4L, PhotoCategory.DEFEITO, NOW.plusSeconds(10));

        List<ServiceOrderPhotoResponse> items =
                mapper.toItems(7, List.of(defectLater, entry, defectTieHigherId, defectTieLowerId));

        assertThat(items).extracting(ServiceOrderPhotoResponse::id).containsExactly(1L, 4L, 5L, 3L);
        assertThat(items)
                .extracting(ServiceOrderPhotoResponse::url)
                .containsExactly(
                        url("os/7/1.webp", "OS-7-ENTRADA-1.webp"),
                        url("os/7/4.webp", "OS-7-DEFEITO-1.webp"),
                        url("os/7/5.webp", "OS-7-DEFEITO-2.webp"),
                        url("os/7/3.webp", "OS-7-DEFEITO-3.webp"));
    }

    @Test
    void shouldMapTheItemFields() {
        ServiceOrderPhoto photo = photo(9L, PhotoCategory.PRONTO, NOW);
        photo.setContentType("image/jpeg");

        ServiceOrderPhotoResponse item = mapper.toItem(7, photo, 2);

        assertThat(item.url()).isEqualTo(url("os/7/9.webp", "OS-7-PRONTO-2.jpg"));
        assertThat(item.thumbnailUrl()).isEqualTo("https://s3.test/os/7/9_thumb.webp");
        assertThat(item.urlExpiresAt()).isEqualTo(EXPIRES);
        assertThat(item.createdAt()).isEqualTo(NOW);
        assertThat(item.technician())
                .isEqualTo(new ServiceOrderPhotoResponse.Technician(3, "Carlos"));
        assertThat(item.sizeBytes()).isEqualTo(1000);
        assertThat(item.width()).isEqualTo(1600);
        assertThat(item.height()).isEqualTo(1200);
    }

    private static String url(String key, String fileName) {
        return "https://s3.test/"
                + key
                + "?d="
                + URLEncoder.encode(
                        "attachment; filename=\"" + fileName + "\"", StandardCharsets.UTF_8);
    }

    private static ServiceOrderPhoto photo(long id, PhotoCategory category, Instant createdAt) {
        Technician technician = new Technician();
        technician.setId(3);
        technician.setName("Carlos");
        ServiceOrderPhoto photo = new ServiceOrderPhoto();
        photo.setId(id);
        photo.setCategory(category);
        photo.setStatus(PhotoStatus.CONFIRMED);
        photo.setStorageKey("os/7/" + id + ".webp");
        photo.setThumbnailKey("os/7/" + id + "_thumb.webp");
        photo.setContentType("image/webp");
        photo.setSizeBytes(1000);
        photo.setThumbnailSizeBytes(100);
        photo.setWidth(1600);
        photo.setHeight(1200);
        photo.setTechnician(technician);
        photo.setCreatedAt(createdAt);
        return photo;
    }

    /** Download URLs echo the key and the disposition, so the test can read them back. */
    private static final class EchoStorage implements PhotoStorage {

        @Override
        public PresignedUpload presignPut(String key, String contentType, long contentLength) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PresignedDownload presignGet(String key, Optional<String> contentDisposition) {
            String query =
                    contentDisposition
                            .map(value -> "?d=" + URLEncoder.encode(value, StandardCharsets.UTF_8))
                            .orElse("");
            return new PresignedDownload(URI.create("https://s3.test/" + key + query), EXPIRES);
        }

        @Override
        public Optional<StoredObject> head(String key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(String key) {
            throw new UnsupportedOperationException();
        }
    }
}

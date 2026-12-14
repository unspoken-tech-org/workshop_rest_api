package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.model.ServiceOrderHistory;
import com.tproject.workshop.model.ServiceOrderPhoto;
import java.util.List;
import org.junit.jupiter.api.Test;

class ServiceOrderPhotoQueryServiceTest {

    private static final String ETAG = "\"abc\"";

    @Test
    void shouldMatchEqualWeakListedOrWildcardTags() {
        assertThat(ServiceOrderPhotoQueryService.matches("\"abc\"", ETAG)).isTrue();
        assertThat(ServiceOrderPhotoQueryService.matches("W/\"abc\"", ETAG)).isTrue();
        assertThat(ServiceOrderPhotoQueryService.matches("\"x\", \"abc\"", ETAG)).isTrue();
        assertThat(ServiceOrderPhotoQueryService.matches("*", ETAG)).isTrue();
    }

    @Test
    void shouldNotMatch_whenHeaderIsMissingOrDifferent() {
        assertThat(ServiceOrderPhotoQueryService.matches(null, ETAG)).isFalse();
        assertThat(ServiceOrderPhotoQueryService.matches(" ", ETAG)).isFalse();
        assertThat(ServiceOrderPhotoQueryService.matches("\"abd\"", ETAG)).isFalse();
    }

    @Test
    void shouldChangeTheETag_whenADeletionHistoryRowIsAdded() {
        List<ServiceOrderPhoto> photos = List.of(photo(1L), photo(2L));

        String without = ServiceOrderPhotoQueryService.etag(photos, List.of(history(10)));
        String with = ServiceOrderPhotoQueryService.etag(photos, List.of(history(10), history(11)));

        assertThat(with).isNotEqualTo(without);
        assertThat(ServiceOrderPhotoQueryService.etag(photos, List.of(history(10))))
                .isEqualTo(without);
    }

    @Test
    void shouldChangeTheETag_whenAPhotoIsRemovedWithoutHistory() {
        List<ServiceOrderHistory> history = List.of(history(10));

        String before = ServiceOrderPhotoQueryService.etag(List.of(photo(1L), photo(2L)), history);
        String after = ServiceOrderPhotoQueryService.etag(List.of(photo(1L)), history);

        assertThat(after).isNotEqualTo(before);
    }

    private static ServiceOrderPhoto photo(long id) {
        ServiceOrderPhoto photo = new ServiceOrderPhoto();
        photo.setId(id);
        photo.setStatus(PhotoStatus.CONFIRMED);
        return photo;
    }

    private static ServiceOrderHistory history(int id) {
        ServiceOrderHistory row = new ServiceOrderHistory();
        row.setId(id);
        return row;
    }
}

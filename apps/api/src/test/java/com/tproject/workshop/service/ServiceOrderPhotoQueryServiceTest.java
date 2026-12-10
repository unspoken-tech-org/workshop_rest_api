package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;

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
}

package com.tproject.workshop.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class PhotoKeysTest {

    private static final UUID PHOTO = UUID.fromString("0b0e8f3c-6f1e-4a53-9a43-1f2d5b7c9e10");

    @Test
    void shouldBuildWebpKeys_whenContentTypeIsWebp() {
        assertThat(PhotoKeys.original(123, PHOTO, "image/webp"))
                .isEqualTo("os/123/0b0e8f3c-6f1e-4a53-9a43-1f2d5b7c9e10.webp");
        assertThat(PhotoKeys.thumbnail(123, PHOTO, "image/webp"))
                .isEqualTo("os/123/0b0e8f3c-6f1e-4a53-9a43-1f2d5b7c9e10_thumb.webp");
    }

    @Test
    void shouldUseJpgExtension_whenContentTypeIsJpeg() {
        assertThat(PhotoKeys.original(7, PHOTO, "IMAGE/JPEG"))
                .isEqualTo("os/7/0b0e8f3c-6f1e-4a53-9a43-1f2d5b7c9e10.jpg");
        assertThat(PhotoKeys.thumbnail(7, PHOTO, "image/jpeg"))
                .isEqualTo("os/7/0b0e8f3c-6f1e-4a53-9a43-1f2d5b7c9e10_thumb.jpg");
    }

    @Test
    void shouldReject_whenContentTypeIsNotSupported() {
        assertThatThrownBy(() -> PhotoKeys.original(1, PHOTO, "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldReject_whenServiceOrderIdIsNotPositive() {
        assertThatThrownBy(() -> PhotoKeys.original(0, PHOTO, "image/webp"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

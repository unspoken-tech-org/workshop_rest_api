package com.tproject.workshop.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class PhotoStoragePropertiesTest {

    @Test
    void shouldApplyDefaults_whenOptionalValuesAreMissing() {
        PhotoStorageProperties properties =
                new PhotoStorageProperties(
                        false, " ", null, null, null, null, null, "", null, null, null, null);

        assertThat(properties.endpoint()).isNull();
        assertThat(properties.region()).isEqualTo("auto");
        assertThat(properties.pathStyle()).isTrue();
        assertThat(properties.chunkedEncoding()).isFalse();
        assertThat(properties.checksumValidation()).isEqualTo(ChecksumMode.WHEN_REQUIRED);
        assertThat(properties.accessKey()).isNull();
        assertThat(properties.uploadUrlTtl()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.downloadUrlTtl()).isEqualTo(Duration.ofMinutes(15));
        assertThat(properties.downloadSigningWindow()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void shouldNameMissingPropertiesWithoutValues_whenValidationFails() {
        PhotoStorageProperties properties =
                new PhotoStorageProperties(
                        true,
                        "ftp://x",
                        null,
                        null,
                        null,
                        null,
                        null,
                        "AKIDSECRET",
                        null,
                        null,
                        null,
                        null);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("endpoint must be an http(s) URL")
                .hasMessageContaining("bucket is required")
                .hasMessageContaining("secret-key is required")
                .hasMessageNotContaining("AKIDSECRET");
    }

    @Test
    void shouldReject_whenMinRemainingLeavesNoSigningWindow() {
        PhotoStorageProperties properties =
                complete(Duration.ofMinutes(15), Duration.ofMinutes(15));

        assertThatThrownBy(properties::validate).hasMessageContaining("download-url-min-remaining");
    }

    @Test
    void shouldAccept_whenConfigurationIsComplete() {
        assertThatCode(complete(null, null)::validate).doesNotThrowAnyException();
    }

    @Test
    void shouldNotPrintCredentials_whenConvertedToString() {
        String text = complete(null, null).toString();

        assertThat(text)
                .doesNotContain("access-value")
                .doesNotContain("secret-value")
                .contains("accessKey=<set>")
                .contains("bucket=photos");
    }

    private static PhotoStorageProperties complete(Duration ttl, Duration minRemaining) {
        return new PhotoStorageProperties(
                true,
                "https://storage.example.test",
                "photos",
                null,
                null,
                null,
                null,
                "access-value",
                "secret-value",
                null,
                ttl,
                minRemaining);
    }
}

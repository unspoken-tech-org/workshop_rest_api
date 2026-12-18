package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.exception.LabelScanException;
import com.tproject.workshop.exception.ValidationException;
import com.tproject.workshop.labelscan.extractor.LabelImage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class LabelScanImagesTest {

    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'E', 'B', 'P', 0};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01};

    @Test
    void shouldDetectMediaTypeByMagicBytes_ignoringDeclaredContentType() {
        assertThat(LabelScanImages.read(part(WEBP, "image/jpeg")).mediaType())
                .isEqualTo(LabelImage.WEBP);
        assertThat(LabelScanImages.read(part(JPEG, "application/octet-stream")).mediaType())
                .isEqualTo(LabelImage.JPEG);
    }

    @Test
    void shouldRejectUnsupportedMedia_whenMagicBytesDoNotMatch() {
        assertThatThrownBy(() ->
                        LabelScanImages.read(part(new byte[] {'G', 'I', 'F', '8'}, "image/webp")))
                .isInstanceOfSatisfying(
                        LabelScanException.class,
                        e ->
                                assertThat(e.getErrorCode())
                                        .isEqualTo(ErrorCode.LABEL_SCAN_UNSUPPORTED_MEDIA));
    }

    @Test
    void shouldAcceptExactly900KiB_andRejectOneByteMore() {
        byte[] limit = new byte[LabelScanImages.MAX_BYTES];
        System.arraycopy(JPEG, 0, limit, 0, JPEG.length);
        byte[] over = new byte[LabelScanImages.MAX_BYTES + 1];
        System.arraycopy(JPEG, 0, over, 0, JPEG.length);

        assertThat(LabelScanImages.read(part(limit, "image/jpeg")).mediaType())
                .isEqualTo(LabelImage.JPEG);
        assertThatThrownBy(() -> LabelScanImages.read(part(over, "image/jpeg")))
                .isInstanceOf(LabelScanImages.TooLargeImageException.class);
    }

    @Test
    void shouldRequireImage() {
        assertThatThrownBy(() -> LabelScanImages.read(null))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> LabelScanImages.read(part(new byte[0], "image/webp")))
                .isInstanceOf(ValidationException.class);
    }

    private static MockMultipartFile part(byte[] bytes, String contentType) {
        return new MockMultipartFile("image", "label", contentType, bytes);
    }
}

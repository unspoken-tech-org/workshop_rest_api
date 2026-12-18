package com.tproject.workshop.labelscan;

import com.tproject.workshop.exception.LabelScanException;
import com.tproject.workshop.exception.PayloadTooLargeException;
import com.tproject.workshop.exception.ValidationException;
import com.tproject.workshop.labelscan.extractor.LabelImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.web.multipart.MultipartFile;

/**
 * Validates a label image by its real bytes: size up to 900 KiB and WebP ({@code RIFF....WEBP}) or
 * JPEG ({@code FF D8 FF}) magic bytes. The declared {@code Content-Type} is ignored.
 */
public final class LabelScanImages {

    public static final int MAX_BYTES = 921_600;

    private LabelScanImages() {}

    /** Reads and validates the part; returns the image with its detected media type. */
    public static LabelImage read(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new ValidationException("A imagem da etiqueta é obrigatória");
        }
        if (image.getSize() > MAX_BYTES) {
            throw tooLarge();
        }
        byte[] bytes;
        try {
            bytes = image.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the label image", e);
        }
        return of(bytes);
    }

    static LabelImage of(byte[] bytes) {
        if (bytes.length == 0) {
            throw new ValidationException("A imagem da etiqueta é obrigatória");
        }
        if (bytes.length > MAX_BYTES) {
            throw tooLarge();
        }
        String mediaType = detect(bytes);
        if (mediaType == null) {
            throw LabelScanException.unsupportedMedia();
        }
        return new LabelImage(bytes, mediaType);
    }

    static String detect(byte[] b) {
        if (b.length >= 3
                && (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8
                && (b[2] & 0xFF) == 0xFF) {
            return LabelImage.JPEG;
        }
        if (b.length >= 12
                && b[0] == 'R'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == 'F'
                && b[8] == 'W'
                && b[9] == 'E'
                && b[10] == 'B'
                && b[11] == 'P') {
            return LabelImage.WEBP;
        }
        return null;
    }

    private static TooLargeImageException tooLarge() {
        return new TooLargeImageException();
    }

    /** 413 {@code payload.too.large}: unchecked carrier of {@link PayloadTooLargeException}. */
    public static final class TooLargeImageException extends RuntimeException {
        TooLargeImageException() {
            super(new PayloadTooLargeException(MAX_BYTES));
        }

        public PayloadTooLargeException payloadTooLarge() {
            return (PayloadTooLargeException) getCause();
        }
    }
}

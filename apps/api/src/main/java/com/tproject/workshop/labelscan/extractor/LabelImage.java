package com.tproject.workshop.labelscan.extractor;

import java.util.Optional;

/** Image input of the label extraction: bytes plus the supported media type. */
public record LabelImage(byte[] imageBytes, String mediaType) {

    public static final String WEBP = "image/webp";
    public static final String JPEG = "image/jpeg";

    public LabelImage {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new IllegalArgumentException("imageBytes must not be empty");
        }
        String normalizedMediaType = Optional.ofNullable(mediaType).map(String::trim).orElse("");
        if (!WEBP.equals(normalizedMediaType) && !JPEG.equals(normalizedMediaType)) {
            throw new IllegalArgumentException("mediaType must be image/webp or image/jpeg");
        }
        imageBytes = imageBytes.clone();
        mediaType = normalizedMediaType;
    }

    @Override
    public byte[] imageBytes() {
        return imageBytes.clone();
    }

    @Override
    public String toString() {
        return "LabelImage[bytes=" + imageBytes.length + ", mediaType=" + mediaType + "]";
    }
}

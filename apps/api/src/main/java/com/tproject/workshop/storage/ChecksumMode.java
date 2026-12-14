package com.tproject.workshop.storage;

import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;

/**
 * {@code app.photos.storage.checksum-validation}: when the SDK computes request checksums (CRC32)
 * and validates response checksums. Some S3-compatible providers reject the extra checksum headers
 * that {@link #WHEN_SUPPORTED} sends, so the default is {@link #WHEN_REQUIRED}.
 */
public enum ChecksumMode {
    WHEN_REQUIRED(
            RequestChecksumCalculation.WHEN_REQUIRED, ResponseChecksumValidation.WHEN_REQUIRED),
    WHEN_SUPPORTED(
            RequestChecksumCalculation.WHEN_SUPPORTED, ResponseChecksumValidation.WHEN_SUPPORTED);

    private final RequestChecksumCalculation request;
    private final ResponseChecksumValidation response;

    ChecksumMode(RequestChecksumCalculation request, ResponseChecksumValidation response) {
        this.request = request;
        this.response = response;
    }

    RequestChecksumCalculation request() {
        return request;
    }

    ResponseChecksumValidation response() {
        return response;
    }
}

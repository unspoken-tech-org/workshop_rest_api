package com.tproject.workshop.exception;

import com.tproject.workshop.errorhandling.ErrorCode;
import java.io.Serial;

/** The photo storage is not configured or did not answer (HTTP 502 photo-storage.unavailable). */
public class PhotoStorageUnavailableException extends DomainException {

    @Serial private static final long serialVersionUID = 1L;

    private PhotoStorageUnavailableException(String message, Throwable cause) {
        super(ErrorCode.PHOTO_STORAGE_UNAVAILABLE, message, cause);
    }

    public static PhotoStorageUnavailableException notConfigured() {
        return new PhotoStorageUnavailableException("Photo storage is not configured", null);
    }

    public static PhotoStorageUnavailableException failed(String operation, Throwable cause) {
        return new PhotoStorageUnavailableException(
                "Photo storage operation failed: " + operation, cause);
    }
}

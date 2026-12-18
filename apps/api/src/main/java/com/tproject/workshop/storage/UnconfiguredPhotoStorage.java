package com.tproject.workshop.storage;

import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import java.util.Optional;

/**
 * Used when {@code app.photos.storage.enabled=false} (local dev, tests, environments without a
 * bucket yet): the API starts normally and every photo operation answers {@code
 * photo-storage.unavailable}.
 */
final class UnconfiguredPhotoStorage implements PhotoStorage {

    @Override
    public PresignedUpload presignPut(String key, String contentType, long contentLength) {
        throw PhotoStorageUnavailableException.notConfigured();
    }

    @Override
    public PresignedDownload presignGet(String key, Optional<String> contentDisposition) {
        throw PhotoStorageUnavailableException.notConfigured();
    }

    @Override
    public Optional<StoredObject> head(String key) {
        throw PhotoStorageUnavailableException.notConfigured();
    }

    @Override
    public boolean isConfigured() {
        return false;
    }

    @Override
    public void delete(String key) {
        throw PhotoStorageUnavailableException.notConfigured();
    }
}

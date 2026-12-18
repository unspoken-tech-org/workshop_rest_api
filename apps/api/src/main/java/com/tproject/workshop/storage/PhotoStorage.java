package com.tproject.workshop.storage;

import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import java.util.Optional;

/**
 * Port to the object storage that keeps the service order photos. The domain only knows this
 * interface and the relative object keys built by {@link PhotoKeys}; bucket, endpoint and
 * credentials stay in configuration ({@code app.photos.storage.*}), so swapping the bucket or the
 * S3-compatible provider is a matter of environment variables and a restart.
 *
 * <p>Every storage failure surfaces as {@link PhotoStorageUnavailableException} (HTTP 502 {@code
 * photo-storage.unavailable}).
 */
public interface PhotoStorage {

    /**
     * Signs an upload URL bound to the given content type and exact size: the storage rejects a
     * body with a different {@code Content-Length} or {@code Content-Type}.
     */
    PresignedUpload presignPut(String key, String contentType, long contentLength);

    /**
     * Signs a download URL. The signing instant is rounded to a time bucket, so repeated calls
     * return the identical URL while enough validity remains (cache-friendly for the clients).
     *
     * @param contentDisposition optional {@code response-content-disposition} (full-size download
     *     only, e.g. {@code attachment; filename="OS-1-entrada-1.webp"}); empty for thumbnails
     */
    PresignedDownload presignGet(String key, Optional<String> contentDisposition);

    /** Metadata of a stored object; empty when the object does not exist. */
    Optional<StoredObject> head(String key);

    /** Whether a real bucket is configured ({@code app.photos.storage.enabled=true}). */
    default boolean isConfigured() {
        return true;
    }

    /**
     * Server-side upload of a small object (e.g. label scan samples). Implementations without a
     * server-side write path answer {@code photo-storage.unavailable}.
     */
    default void put(String key, byte[] content, String contentType) {
        throw PhotoStorageUnavailableException.notConfigured();
    }

    /** Deletes the object. A missing object counts as success. */
    void delete(String key);
}

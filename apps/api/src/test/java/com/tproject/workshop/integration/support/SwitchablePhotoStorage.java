package com.tproject.workshop.integration.support;

import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import com.tproject.workshop.storage.ChecksumMode;
import com.tproject.workshop.storage.PhotoStorage;
import com.tproject.workshop.storage.PhotoStorageProperties;
import com.tproject.workshop.storage.PresignedDownload;
import com.tproject.workshop.storage.PresignedUpload;
import com.tproject.workshop.storage.S3PhotoStorage;
import com.tproject.workshop.storage.StoredObject;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link PhotoStorage} of the single integration-test context (registered by {@link
 * PhotoStorageTestConfig}). By default it delegates to the storage the application configured
 * (disabled in tests); a test switches it to a real S3 server ({@link S3TestServer}) or to a broken
 * storage, and {@link DatabaseCleanerTestExecutionListener} switches it back before every test.
 */
public class SwitchablePhotoStorage implements PhotoStorage {

    private final PhotoStorage configured;
    private final Clock clock;
    private volatile PhotoStorage delegate;
    private final AtomicReference<String> hookKey = new AtomicReference<>();
    private volatile Runnable hook;

    SwitchablePhotoStorage(PhotoStorage configured, Clock clock) {
        this.configured = configured;
        this.clock = clock;
        this.delegate = configured;
    }

    /** Uses a fresh bucket on the S3 test server and returns its name. */
    public String useS3() {
        return useS3(clock);
    }

    /** As {@link #useS3()}, signing URLs with {@code signingClock} (e.g. to move the window). */
    public String useS3(Clock signingClock) {
        String bucket = "photos-api-" + UUID.randomUUID().toString().substring(0, 12);
        S3TestServer.createBucket(bucket);
        switchTo(
                S3PhotoStorage.create(
                        new PhotoStorageProperties(
                                true,
                                S3TestServer.endpoint(),
                                bucket,
                                S3TestServer.REGION,
                                true,
                                false,
                                ChecksumMode.WHEN_REQUIRED,
                                S3TestServer.ACCESS_KEY,
                                S3TestServer.SECRET_KEY,
                                null,
                                null,
                                null),
                        signingClock));
        return bucket;
    }

    /** Every operation fails as an unreachable storage does. */
    public void useUnavailable() {
        switchTo(new UnavailablePhotoStorage());
    }

    /**
     * Runs {@code action} once, right after the next {@link #head(String)} of {@code key} returns
     * (e.g. to change the database between the storage check and the order lock).
     */
    public void afterHead(String key, Runnable action) {
        hook = action;
        hookKey.set(key);
    }

    /** Back to the storage the application configured, without hooks. */
    public void reset() {
        hookKey.set(null);
        hook = null;
        switchTo(configured);
    }

    private synchronized void switchTo(PhotoStorage next) {
        PhotoStorage previous = delegate;
        delegate = next;
        if (previous != configured && previous instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                throw new IllegalStateException("Could not close the previous photo storage", e);
            }
        }
    }

    @Override
    public PresignedUpload presignPut(String key, String contentType, long contentLength) {
        return delegate.presignPut(key, contentType, contentLength);
    }

    @Override
    public PresignedDownload presignGet(String key, Optional<String> contentDisposition) {
        return delegate.presignGet(key, contentDisposition);
    }

    @Override
    public Optional<StoredObject> head(String key) {
        Optional<StoredObject> stored = delegate.head(key);
        String expected = hookKey.get();
        // compareAndSet compares references: pass the stored instance, not the argument.
        if (key.equals(expected) && hookKey.compareAndSet(expected, null)) {
            Runnable action = hook;
            hook = null;
            action.run();
        }
        return stored;
    }

    @Override
    public boolean isConfigured() {
        return delegate.isConfigured();
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        delegate.put(key, content, contentType);
    }

    @Override
    public void delete(String key) {
        delegate.delete(key);
    }

    private static final class UnavailablePhotoStorage implements PhotoStorage {

        private static PhotoStorageUnavailableException failure(String operation) {
            return PhotoStorageUnavailableException.failed(
                    operation, new IllegalStateException("storage down (test)"));
        }

        @Override
        public PresignedUpload presignPut(String key, String contentType, long contentLength) {
            throw failure("presign");
        }

        @Override
        public PresignedDownload presignGet(String key, Optional<String> contentDisposition) {
            throw failure("presign");
        }

        @Override
        public Optional<StoredObject> head(String key) {
            throw failure("head");
        }

        @Override
        public void put(String key, byte[] content, String contentType) {
            throw failure("put");
        }

        @Override
        public void delete(String key) {
            throw failure("delete");
        }
    }
}

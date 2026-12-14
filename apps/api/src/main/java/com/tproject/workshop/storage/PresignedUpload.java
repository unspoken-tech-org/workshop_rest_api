package com.tproject.workshop.storage;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

/**
 * Signed upload URL.
 *
 * @param headers headers the client must send with the {@code PUT}, exactly as signed
 */
public record PresignedUpload(URI url, Instant expiresAt, Map<String, String> headers) {

    public PresignedUpload {
        headers = Map.copyOf(headers);
    }
}

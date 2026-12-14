package com.tproject.workshop.storage;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Relative object keys of the service order photos. The database stores only these keys, never the
 * bucket, the endpoint or a URL.
 *
 * <ul>
 *   <li>full size: {@code os/{serviceOrderId}/{photoUuid}.webp}
 *   <li>thumbnail: {@code os/{serviceOrderId}/{photoUuid}_thumb.webp}
 * </ul>
 *
 * The extension follows the content type: {@code .webp} for {@code image/webp}, {@code .jpg} for
 * {@code image/jpeg}.
 */
public final class PhotoKeys {

    public static final String WEBP = "image/webp";
    public static final String JPEG = "image/jpeg";

    private PhotoKeys() {}

    public static String original(long serviceOrderId, UUID photoId, String contentType) {
        return prefix(serviceOrderId, photoId) + "." + extension(contentType);
    }

    public static String thumbnail(long serviceOrderId, UUID photoId, String contentType) {
        return prefix(serviceOrderId, photoId) + "_thumb." + extension(contentType);
    }

    /** File extension for a supported photo content type. */
    public static String extension(String contentType) {
        String normalized =
                Objects.requireNonNull(contentType, "contentType must not be null")
                        .trim()
                        .toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case WEBP -> "webp";
            case JPEG -> "jpg";
            default ->
                    throw new IllegalArgumentException(
                            "Unsupported photo content type: " + contentType);
        };
    }

    private static String prefix(long serviceOrderId, UUID photoId) {
        if (serviceOrderId <= 0) {
            throw new IllegalArgumentException("serviceOrderId must be positive");
        }
        Objects.requireNonNull(photoId, "photoId must not be null");
        return "os/" + serviceOrderId + "/" + photoId;
    }
}

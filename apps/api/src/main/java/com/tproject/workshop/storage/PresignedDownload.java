package com.tproject.workshop.storage;

import java.net.URI;
import java.time.Instant;

/** Signed download URL. */
public record PresignedDownload(URI url, Instant expiresAt) {}

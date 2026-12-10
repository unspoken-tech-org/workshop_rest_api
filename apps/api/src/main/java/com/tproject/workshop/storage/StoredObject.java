package com.tproject.workshop.storage;

/** Metadata returned by {@link PhotoStorage#head(String)}. */
public record StoredObject(long contentLength, String contentType) {}

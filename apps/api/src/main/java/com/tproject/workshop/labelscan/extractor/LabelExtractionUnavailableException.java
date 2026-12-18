package com.tproject.workshop.labelscan.extractor;

/**
 * Raised when the label extractor is unavailable, rejects the request or returns an invalid
 * response. The message is generic and never includes provider internals, credentials, image bytes
 * or extracted text.
 */
public class LabelExtractionUnavailableException extends RuntimeException {

    public LabelExtractionUnavailableException(String message) {
        super(message);
    }
}

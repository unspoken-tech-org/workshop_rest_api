package com.tproject.workshop.labelscan.extractor;

/**
 * Provider-agnostic port that extracts the fields of an equipment label from an image.
 *
 * <p>Implementations receive only the image bytes and media type. No customer data (id, name,
 * document, phone, address) is part of the contract and none may be sent to an external provider.
 */
public interface LabelExtractor {

    /**
     * Extracts the label fields and telemetry from the image.
     *
     * @throws LabelExtractionUnavailableException when the provider is unavailable, rejects the
     *     request or returns an invalid response; the message never carries image data, provider
     *     internals or credentials
     */
    LabelExtractionResult extract(LabelImage image);
}

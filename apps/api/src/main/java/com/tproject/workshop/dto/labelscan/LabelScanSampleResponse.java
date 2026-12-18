package com.tproject.workshop.dto.labelscan;

import java.time.OffsetDateTime;
import java.util.UUID;

/** {@code PUT /v1/label-scans/{scanId}/sample}: same body on first save and on replay. */
public record LabelScanSampleResponse(UUID scanId, OffsetDateTime savedAt) {}

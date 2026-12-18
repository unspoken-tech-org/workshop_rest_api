package com.tproject.workshop.repository.jdbc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** JDBC access to {@code label_scans} and the catalog lookups of the deterministic matching. */
public interface LabelScanRepositoryJdbc {

    record CatalogEntry(int id, String name) {}

    record ScanRow(
            UUID id,
            int customerId,
            String extractedJson,
            String suggestionJson,
            Instant consumedAt,
            Instant sampleSavedAt) {}

    record NewScan(
            int customerId,
            String extractedJson,
            String suggestionJson,
            String llmModel,
            int latencyMs,
            Integer tokensIn,
            Integer tokensOut,
            Long costMicros) {}

    record Sample(
            String sha256,
            int sizeBytes,
            String contentType,
            String triggerReason,
            String qualityIssue,
            Instant savedAt,
            Instant expiresAt) {}

    record ExpiredSample(UUID id, String contentType) {}

    long countCreatedSince(Instant from);

    UUID insert(NewScan scan);

    Optional<ScanRow> findById(UUID id);

    /** Atomic consumption: 1 when this call consumed the scan, 0 when it was already used. */
    int consume(UUID id, int customerDeviceId, String savedSnapshotJson, Instant consumedAt);

    /** Stores the sample columns once; 0 when a sample was already saved. */
    int saveSample(UUID id, Sample sample);

    Optional<CatalogEntry> findBrandByNameKey(String nameKey);

    Optional<CatalogEntry> findModelByNameKey(String nameKey);

    Optional<CatalogEntry> findTypeByNameKey(String nameKey);

    List<CatalogEntry> findAllTypes();

    /** Most used type of the exact brand+model in customer devices (ties: lowest type id). */
    Optional<CatalogEntry> findMostUsedType(int brandId, int modelId);

    boolean serialExistsOnOtherCustomer(int customerId, String serialNumber);

    Map<Integer, String> findDeviceVoltages(int customerId);

    int deleteCreatedBefore(Instant cutoff);

    List<ExpiredSample> findExpiredSamples(Instant now, int limit);

    int clearSample(UUID id);
}

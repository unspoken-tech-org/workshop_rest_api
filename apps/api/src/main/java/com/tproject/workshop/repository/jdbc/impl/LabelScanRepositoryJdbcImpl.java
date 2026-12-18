package com.tproject.workshop.repository.jdbc.impl;

import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class LabelScanRepositoryJdbcImpl implements LabelScanRepositoryJdbc {

    private final NamedParameterJdbcTemplate jdbc;

    @Override
    public long countCreatedSince(Instant from) {
        Long count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM label_scans WHERE created_at >= :from",
                        new MapSqlParameterSource("from", Timestamp.from(from)),
                        Long.class);
        return count == null ? 0 : count;
    }

    @Override
    public UUID insert(NewScan scan) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("customerId", scan.customerId())
                        .addValue("extracted", scan.extractedJson())
                        .addValue("suggestion", scan.suggestionJson())
                        .addValue("llmModel", scan.llmModel())
                        .addValue("latencyMs", scan.latencyMs())
                        .addValue("tokensIn", scan.tokensIn())
                        .addValue("tokensOut", scan.tokensOut())
                        .addValue("costMicros", scan.costMicros());
        return jdbc.queryForObject(
                """
                INSERT INTO label_scans (id_customer, extracted, suggestion, llm_model, latency_ms,
                    tokens_in, tokens_out, cost_micros)
                VALUES (:customerId, CAST(:extracted AS jsonb), CAST(:suggestion AS jsonb),
                    :llmModel, :latencyMs, :tokensIn, :tokensOut, :costMicros)
                RETURNING id
                """,
                params,
                UUID.class);
    }

    @Override
    public Optional<ScanRow> findById(UUID id) {
        return jdbc
                .query(
                        """
                        SELECT id, id_customer, extracted::text AS extracted,
                            suggestion::text AS suggestion, consumed_at, sample_saved_at
                        FROM label_scans WHERE id = :id
                        """,
                        new MapSqlParameterSource("id", id),
                        (rs, n) ->
                                new ScanRow(
                                        rs.getObject("id", UUID.class),
                                        rs.getInt("id_customer"),
                                        rs.getString("extracted"),
                                        rs.getString("suggestion"),
                                        instant(rs, "consumed_at"),
                                        instant(rs, "sample_saved_at")))
                .stream()
                .findFirst();
    }

    @Override
    public int consume(
            UUID id, int customerDeviceId, String savedSnapshotJson, Instant consumedAt) {
        return jdbc.update(
                """
                UPDATE label_scans
                SET consumed_at = :consumedAt, id_customer_device = :deviceId,
                    saved_snapshot = CAST(:snapshot AS jsonb)
                WHERE id = :id AND consumed_at IS NULL
                """,
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("deviceId", customerDeviceId)
                        .addValue("snapshot", savedSnapshotJson)
                        .addValue("consumedAt", Timestamp.from(consumedAt)));
    }

    @Override
    public int saveSample(UUID id, Sample sample) {
        return jdbc.update(
                """
                UPDATE label_scans
                SET sample_saved_at = :savedAt, sample_sha256 = :sha256,
                    sample_size_bytes = :sizeBytes, sample_content_type = :contentType,
                    sample_trigger_reason = :triggerReason, sample_quality_issue = :qualityIssue,
                    sample_expires_at = :expiresAt
                WHERE id = :id AND sample_saved_at IS NULL
                """,
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("savedAt", Timestamp.from(sample.savedAt()))
                        .addValue("sha256", sample.sha256())
                        .addValue("sizeBytes", sample.sizeBytes())
                        .addValue("contentType", sample.contentType())
                        .addValue("triggerReason", sample.triggerReason())
                        .addValue("qualityIssue", sample.qualityIssue())
                        .addValue("expiresAt", Timestamp.from(sample.expiresAt())));
    }

    @Override
    public Optional<CatalogEntry> findBrandByNameKey(String nameKey) {
        return catalogByKey("SELECT id, brand AS name FROM brands WHERE name_key = :key", nameKey);
    }

    @Override
    public Optional<CatalogEntry> findModelByNameKey(String nameKey) {
        return catalogByKey("SELECT id, model AS name FROM models WHERE name_key = :key", nameKey);
    }

    @Override
    public Optional<CatalogEntry> findTypeByNameKey(String nameKey) {
        return catalogByKey("SELECT id, type AS name FROM types WHERE name_key = :key", nameKey);
    }

    @Override
    public List<CatalogEntry> findAllTypes() {
        return jdbc.query(
                "SELECT id, type AS name FROM types ORDER BY id",
                new MapSqlParameterSource(),
                (rs, n) -> new CatalogEntry(rs.getInt("id"), rs.getString("name")));
    }

    @Override
    public Optional<CatalogEntry> findMostUsedType(int brandId, int modelId) {
        return jdbc
                .query(
                        """
                        SELECT t.id, t.type AS name
                        FROM customer_devices cd
                        JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
                        JOIN types t ON t.id = bmt.id_type
                        WHERE bmt.id_brand = :brandId AND bmt.id_model = :modelId
                        GROUP BY t.id, t.type
                        ORDER BY count(*) DESC, t.id ASC
                        LIMIT 1
                        """,
                        new MapSqlParameterSource()
                                .addValue("brandId", brandId)
                                .addValue("modelId", modelId),
                        (rs, n) -> new CatalogEntry(rs.getInt("id"), rs.getString("name")))
                .stream()
                .findFirst();
    }

    @Override
    public boolean serialExistsOnOtherCustomer(int customerId, String serialNumber) {
        Boolean exists =
                jdbc.queryForObject(
                        """
                        SELECT EXISTS (
                            SELECT 1 FROM customer_devices
                            WHERE lower(trim(serial_number)) = lower(trim(:serial))
                              AND id_customer <> :customerId)
                        """,
                        new MapSqlParameterSource()
                                .addValue("serial", serialNumber)
                                .addValue("customerId", customerId),
                        Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public Map<Integer, String> findDeviceVoltages(int customerId) {
        Map<Integer, String> voltages = new HashMap<>();
        jdbc.query(
                "SELECT id, voltage FROM customer_devices WHERE id_customer = :customerId",
                new MapSqlParameterSource("customerId", customerId),
                rs -> {
                    voltages.put(rs.getInt("id"), rs.getString("voltage"));
                });
        return voltages;
    }

    @Override
    public int deleteCreatedBefore(Instant cutoff) {
        return jdbc.update(
                "DELETE FROM label_scans WHERE created_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    @Override
    public List<ExpiredSample> findExpiredSamples(Instant now, int limit) {
        return jdbc.query(
                """
                SELECT id, sample_content_type FROM label_scans
                WHERE sample_expires_at IS NOT NULL AND sample_expires_at <= :now
                ORDER BY sample_expires_at
                LIMIT :limit
                """,
                new MapSqlParameterSource()
                        .addValue("now", Timestamp.from(now))
                        .addValue("limit", limit),
                (rs, n) ->
                        new ExpiredSample(
                                rs.getObject("id", UUID.class),
                                rs.getString("sample_content_type")));
    }

    @Override
    public int clearSample(UUID id) {
        return jdbc.update(
                """
                UPDATE label_scans
                SET sample_saved_at = NULL, sample_sha256 = NULL, sample_size_bytes = NULL,
                    sample_content_type = NULL, sample_trigger_reason = NULL,
                    sample_quality_issue = NULL, sample_expires_at = NULL
                WHERE id = :id
                """,
                new MapSqlParameterSource("id", id));
    }

    private Optional<CatalogEntry> catalogByKey(String sql, String nameKey) {
        if (nameKey == null || nameKey.isEmpty()) {
            return Optional.empty();
        }
        return jdbc
                .query(
                        sql,
                        new MapSqlParameterSource("key", nameKey),
                        (rs, n) -> new CatalogEntry(rs.getInt("id"), rs.getString("name")))
                .stream()
                .findFirst();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}

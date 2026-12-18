package com.tproject.workshop.labelscan;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.config.TimeConfig;
import com.tproject.workshop.dto.labelscan.LabelScanResponse;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.Extracted;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.Field;
import com.tproject.workshop.dto.labelscan.LabelScanSampleResponse;
import com.tproject.workshop.exception.DomainException;
import com.tproject.workshop.exception.LabelScanDailyLimitException;
import com.tproject.workshop.exception.LabelScanException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.ValidationException;
import com.tproject.workshop.labelscan.extractor.ExtractedField;
import com.tproject.workshop.labelscan.extractor.LabelExtractionResult;
import com.tproject.workshop.labelscan.extractor.LabelExtractionUnavailableException;
import com.tproject.workshop.labelscan.extractor.LabelExtractor;
import com.tproject.workshop.labelscan.extractor.LabelImage;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.NewScan;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.Sample;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.ScanRow;
import com.tproject.workshop.storage.PhotoKeys;
import com.tproject.workshop.storage.PhotoStorage;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * {@code POST /v1/label-scans} and {@code PUT /v1/label-scans/{scanId}/sample} (A1 contract §4.2,
 * §4.3, §4.5). Logs and metrics carry only technical codes: never images, extracted text or
 * customer data.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabelScanService {

    public static final String SAMPLE_PREFIX = "label-scan-samples/";
    static final Duration SAMPLE_RETENTION = Duration.ofDays(90);

    private final LabelExtractor extractor;
    private final LabelScanMatcher matcher;
    private final LabelScanRepositoryJdbc repository;
    private final CustomerRepository customerRepository;
    private final LabelScanProperties properties;
    private final PhotoStorage photoStorage;
    private final LabelScanMetrics metrics;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public LabelScanResponse create(String rawCustomerId, MultipartFile image) {
        long started = System.nanoTime();
        try {
            LabelScanResponse response = doCreate(rawCustomerId, image);
            metrics.request(LabelScanMetrics.OPERATION_CREATE, 201, since(started));
            return response;
        } catch (RuntimeException e) {
            metrics.request(LabelScanMetrics.OPERATION_CREATE, statusOf(e), since(started));
            throw e;
        }
    }

    public LabelScanSampleResponse saveSample(String rawScanId, MultipartFile image) {
        long started = System.nanoTime();
        try {
            LabelScanSampleResponse response = doSaveSample(rawScanId, image);
            metrics.request(LabelScanMetrics.OPERATION_SAMPLE, 200, since(started));
            return response;
        } catch (RuntimeException e) {
            metrics.request(LabelScanMetrics.OPERATION_SAMPLE, statusOf(e), since(started));
            throw e;
        }
    }

    private LabelScanResponse doCreate(String rawCustomerId, MultipartFile image) {
        int customerId = parseCustomerId(rawCustomerId);
        if (image == null || image.isEmpty()) {
            throw new ValidationException("A imagem da etiqueta é obrigatória");
        }
        if (!customerRepository.existsById(customerId)) {
            throw NotFoundException.of("Cliente", customerId);
        }
        LabelImage labelImage = LabelScanImages.read(image);
        enforceDailyLimit();

        LabelExtractionResult extraction;
        try {
            extraction = extractor.extract(labelImage);
        } catch (LabelExtractionUnavailableException e) {
            log.warn("Label extraction unavailable for a scan request");
            throw LabelScanException.extractionUnavailable();
        }

        LabelScanMatcher.Result match = matcher.match(customerId, extraction);
        Extracted extracted = toExtracted(extraction);
        String qualityIssue =
                extraction.qualityIssue() == null ? null : extraction.qualityIssue().name();
        UUID scanId =
                repository.insert(
                        new NewScan(
                                customerId,
                                toJson(extractedJson(extracted, qualityIssue)),
                                toJson(suggestionJson(match)),
                                extraction.telemetry().llmModel(),
                                (int)
                                        Math.min(
                                                Integer.MAX_VALUE,
                                                extraction.telemetry().latencyMs()),
                                extraction.telemetry().tokensIn(),
                                extraction.telemetry().tokensOut(),
                                extraction.telemetry().costMicros()));
        return new LabelScanResponse(
                scanId,
                qualityIssue,
                sampleCollectionAvailable() && isSampleTrigger(qualityIssue, extracted),
                extracted,
                match.suggestion(),
                match.existingDevice(),
                match.serialOnOtherCustomer());
    }

    private LabelScanSampleResponse doSaveSample(String rawScanId, MultipartFile image) {
        UUID scanId = parseScanId(rawScanId);
        if (image == null || image.isEmpty()) {
            throw new ValidationException("A imagem da etiqueta é obrigatória");
        }
        ScanRow scan =
                repository
                        .findById(scanId)
                        .orElseThrow(() -> NotFoundException.ofFeminine("Leitura", scanId));
        LabelImage labelImage = LabelScanImages.read(image);
        JsonNode extracted = readJson(scan.extractedJson());
        String qualityIssue = textOrNull(extracted.get("qualityIssue"));
        boolean empty = isEmptyExtraction(extracted);
        if (!sampleCollectionAvailable() || (qualityIssue == null && !empty)) {
            throw LabelScanException.sampleNotEligible();
        }
        if (scan.sampleSavedAt() != null) {
            return new LabelScanSampleResponse(scanId, utc(scan.sampleSavedAt()));
        }

        byte[] bytes = labelImage.imageBytes();
        String key = sampleKey(scanId, labelImage.mediaType());
        photoStorage.put(key, bytes, labelImage.mediaType());
        Instant savedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int updated;
        try {
            updated =
                    repository.saveSample(
                            scanId,
                            new Sample(
                                    sha256(bytes),
                                    bytes.length,
                                    labelImage.mediaType(),
                                    qualityIssue != null ? "QUALITY_ISSUE" : "EMPTY_EXTRACTION",
                                    qualityIssue,
                                    savedAt,
                                    savedAt.plus(SAMPLE_RETENTION)));
        } catch (RuntimeException e) {
            deleteQuietly(key);
            throw e;
        }
        if (updated == 0) {
            // A concurrent request saved first: answer with its savedAt (idempotent replay).
            Instant existing =
                    repository.findById(scanId).map(ScanRow::sampleSavedAt).orElse(savedAt);
            return new LabelScanSampleResponse(scanId, utc(existing));
        }
        return new LabelScanSampleResponse(scanId, utc(savedAt));
    }

    public static String sampleKey(UUID scanId, String contentType) {
        return SAMPLE_PREFIX + scanId + "." + PhotoKeys.extension(contentType);
    }

    private void enforceDailyLimit() {
        int limit = properties.dailyLimit();
        if (limit <= 0) {
            return;
        }
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, TimeConfig.WORKSHOP_ZONE);
        Instant startOfDay = today.atStartOfDay(TimeConfig.WORKSHOP_ZONE).toInstant();
        if (repository.countCreatedSince(startOfDay) >= limit) {
            Instant nextMidnight =
                    today.plusDays(1).atStartOfDay(TimeConfig.WORKSHOP_ZONE).toInstant();
            long seconds =
                    (long) Math.ceil(Duration.between(now, nextMidnight).toMillis() / 1000.0);
            throw new LabelScanDailyLimitException(seconds);
        }
    }

    private boolean sampleCollectionAvailable() {
        return Boolean.TRUE.equals(properties.sampleCollectionEnabled())
                && photoStorage.isConfigured();
    }

    private static boolean isSampleTrigger(String qualityIssue, Extracted extracted) {
        return qualityIssue != null
                || List.of(
                                extracted.brand(),
                                extracted.model(),
                                extracted.labelType(),
                                extracted.serialNumber(),
                                extracted.voltage())
                        .stream()
                        .allMatch(f -> f.value() == null);
    }

    static boolean isEmptyExtraction(JsonNode extracted) {
        for (String field : List.of("brand", "model", "labelType", "serialNumber", "voltage")) {
            JsonNode node = extracted.path(field).get("value");
            if (node != null && !node.isNull()) {
                return false;
            }
        }
        return true;
    }

    private static Extracted toExtracted(LabelExtractionResult r) {
        return new Extracted(
                field(r.brand()),
                field(r.model()),
                field(r.labelType()),
                field(r.serialNumber()),
                new Field(
                        LabelScanMatcher.canonicalVoltage(r.voltage().value()),
                        LabelScanMatcher.canonicalVoltage(r.voltage().value()) == null
                                ? 0.0
                                : r.voltage().confidence()));
    }

    private static Field field(ExtractedField f) {
        return new Field(f.value(), f.confidence());
    }

    private static Map<String, Object> extractedJson(Extracted extracted, String qualityIssue) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("brand", extracted.brand());
        json.put("model", extracted.model());
        json.put("labelType", extracted.labelType());
        json.put("serialNumber", extracted.serialNumber());
        json.put("voltage", extracted.voltage());
        json.put("qualityIssue", qualityIssue);
        return json;
    }

    private static Map<String, Object> suggestionJson(LabelScanMatcher.Result match) {
        Map<String, Object> existing = new LinkedHashMap<>();
        existing.put("match", match.existingDevice().match());
        existing.put(
                "candidateIds",
                match.existingDevice().candidates().stream()
                        .map(LabelScanResponse.Candidate::id)
                        .toList());
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("type", match.suggestion().type());
        json.put("brand", match.suggestion().brand());
        json.put("model", match.suggestion().model());
        json.put("serialNumber", match.suggestion().serialNumber());
        json.put("voltage", match.suggestion().voltage());
        json.put("existingDevice", existing);
        json.put("serialOnOtherCustomer", match.serialOnOtherCustomer());
        return json;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize label scan data");
        }
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored label scan data is not valid JSON");
        }
    }

    static String textOrNull(JsonNode node) {
        return node == null || node.isNull() ? null : node.asText();
    }

    private void deleteQuietly(String key) {
        try {
            photoStorage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Label scan sample cleanup after a failed save was deferred to retention");
        }
    }

    static int parseCustomerId(String raw) {
        try {
            int id = Integer.parseInt(raw == null ? "" : raw.trim());
            if (id <= 0) {
                throw new ValidationException("O id do cliente deve ser positivo");
            }
            return id;
        } catch (NumberFormatException e) {
            throw new ValidationException("O id do cliente é obrigatório e deve ser numérico");
        }
    }

    public static UUID parseScanId(String raw) {
        try {
            return UUID.fromString(raw == null ? "" : raw.trim());
        } catch (IllegalArgumentException e) {
            throw new ValidationException("O id da leitura de etiqueta deve ser um UUID válido");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Duration since(long startedNanos) {
        return Duration.ofNanos(System.nanoTime() - startedNanos);
    }

    private static int statusOf(RuntimeException e) {
        if (e instanceof DomainException domain) {
            return domain.getErrorCode().status().value();
        }
        if (e instanceof LabelScanImages.TooLargeImageException) {
            return HttpStatus.PAYLOAD_TOO_LARGE.value();
        }
        return HttpStatus.INTERNAL_SERVER_ERROR.value();
    }
}

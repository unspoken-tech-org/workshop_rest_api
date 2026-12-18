package com.tproject.workshop.labelscan;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.exception.LabelScanException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.ValidationException;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.CustomerDevice;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.ScanRow;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Validates and consumes a {@code labelScanId} inside the caller's save transaction (contract
 * §4.4). {@link #validate} never changes anything; {@link #consume} runs {@code UPDATE ... WHERE
 * consumed_at IS NULL}: the row lock serializes concurrent saves and the loser gets {@code 409
 * label-scan.already-used}, rolling back its whole save.
 */
@Component
@RequiredArgsConstructor
public class LabelScanConsumption {

    /** Which save is consuming the scan. */
    public enum Target {
        /** {@code POST /v1/service-orders} with {@code newDevice}: any detected match. */
        NEW_DEVICE,
        /** {@code POST /v1/service-orders} with {@code customerDeviceId}: SERIAL match on it. */
        ORDER_EXISTING_DEVICE,
        /** {@code PATCH /v1/customer-devices/{id}}: MODEL_WITHOUT_SERIAL listing the device. */
        DEVICE_PATCH
    }

    private final LabelScanRepositoryJdbc repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** Checks the scan for the save; returns its id. Nothing is consumed here. */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public UUID validate(String rawScanId, int customerId, Target target, Integer deviceId) {
        UUID scanId = LabelScanService.parseScanId(rawScanId);
        ScanRow scan =
                repository
                        .findById(scanId)
                        .orElseThrow(
                                () -> NotFoundException.ofFeminine("Leitura de etiqueta", scanId));
        if (scan.customerId() != customerId) {
            throw new ValidationException("A leitura de etiqueta pertence a outro cliente");
        }
        if (scan.consumedAt() != null) {
            throw LabelScanException.alreadyUsed();
        }
        JsonNode extracted = read(scan.extractedJson());
        if (LabelScanService.textOrNull(extracted.get("qualityIssue")) != null
                || LabelScanService.isEmptyExtraction(extracted)) {
            throw new ValidationException(
                    "A leitura de etiqueta não pode ser usada (problema de qualidade ou vazia)");
        }
        JsonNode existing = read(scan.suggestionJson()).path("existingDevice");
        String match = existing.path("match").asText(LabelScanMatcher.MATCH_NONE);
        switch (target) {
            case NEW_DEVICE -> {
                // Accepted whatever was detected: the user may have rejected the suggestion.
            }
            case ORDER_EXISTING_DEVICE -> {
                if (!LabelScanMatcher.MATCH_SERIAL.equals(match)
                        || !containsId(existing, deviceId)) {
                    throw new ValidationException(
                            "A leitura de etiqueta não corresponde ao aparelho informado");
                }
            }
            case DEVICE_PATCH -> {
                if (!LabelScanMatcher.MATCH_MODEL_WITHOUT_SERIAL.equals(match)
                        || !containsId(existing, deviceId)) {
                    throw new ValidationException(
                            "A leitura de etiqueta não corresponde ao aparelho informado");
                }
            }
        }
        return scanId;
    }

    /** Consumes the scan in the caller's transaction with the final device snapshot. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(UUID scanId, CustomerDevice device) {
        int updated = repository.consume(scanId, device.getId(), snapshot(device), clock.instant());
        if (updated != 1) {
            throw LabelScanException.alreadyUsed();
        }
    }

    private String snapshot(CustomerDevice device) {
        BrandsModelsTypes bmt = device.getBrandsModelsTypes();
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("type", bmt.getIdType().getType());
        json.put("brand", bmt.getIdBrand().getBrand());
        json.put("model", bmt.getIdModel().getModel());
        json.put("serialNumber", device.getSerialNumber());
        json.put("voltage", device.getVoltage() == null ? null : device.getVoltage().name());
        try {
            return objectMapper.writeValueAsString(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize the saved snapshot");
        }
    }

    private static boolean containsId(JsonNode existing, Integer deviceId) {
        if (deviceId == null) {
            return false;
        }
        return StreamSupport.stream(existing.path("candidateIds").spliterator(), false)
                .anyMatch(node -> node.asInt() == deviceId);
    }

    private JsonNode read(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored label scan data is not valid JSON");
        }
    }
}

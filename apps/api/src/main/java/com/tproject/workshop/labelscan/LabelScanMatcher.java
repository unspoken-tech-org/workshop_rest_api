package com.tproject.workshop.labelscan;

import com.tproject.workshop.dto.customerdevice.CustomerDeviceSummaryResponse;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.BrandSuggestion;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.Candidate;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.ExistingDevice;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.ModelSuggestion;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.Suggestion;
import com.tproject.workshop.dto.labelscan.LabelScanResponse.TypeSuggestion;
import com.tproject.workshop.enums.DeviceVoltage;
import com.tproject.workshop.labelscan.extractor.LabelExtractionResult;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.CatalogEntry;
import com.tproject.workshop.service.CustomerDeviceQueries;
import com.tproject.workshop.utils.CatalogName;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Deterministic matching of an extraction against the catalog ({@code name_key}) and the customer's
 * devices (contract §2.1 and §4.2). Never creates catalog entries, never calls another LLM and
 * never exposes data of another customer (only the {@code serialOnOtherCustomer} flag).
 */
@Component
@RequiredArgsConstructor
public class LabelScanMatcher {

    public static final String MATCH_SERIAL = "SERIAL";
    public static final String MATCH_MODEL_WITHOUT_SERIAL = "MODEL_WITHOUT_SERIAL";
    public static final String MATCH_NONE = "NONE";

    private final LabelScanRepositoryJdbc repository;
    private final CustomerDeviceQueries customerDeviceQueries;

    public record Result(
            Suggestion suggestion, ExistingDevice existingDevice, boolean serialOnOtherCustomer) {}

    public static Result skipped() {
        return new Result(emptySuggestion(), new ExistingDevice(MATCH_NONE, List.of()), false);
    }

    static Suggestion emptySuggestion() {
        return new Suggestion(
                new TypeSuggestion(null, null),
                new BrandSuggestion(null, null),
                new ModelSuggestion(null, null),
                null,
                null);
    }

    public Result match(int customerId, LabelExtractionResult extraction) {
        if (extraction.qualityIssue() != null) {
            return skipped();
        }
        Optional<CatalogEntry> brand =
                repository.findBrandByNameKey(CatalogName.nameKey(extraction.brand().value()));
        Optional<CatalogEntry> model =
                repository.findModelByNameKey(CatalogName.nameKey(extraction.model().value()));
        Optional<CatalogEntry> type = matchType(brand, model, extraction.labelType().value());
        String serial = extraction.serialNumber().value();
        String voltage = canonicalVoltage(extraction.voltage().value());

        Suggestion suggestion =
                new Suggestion(
                        new TypeSuggestion(
                                type.map(CatalogEntry::name).orElse(null),
                                type.map(CatalogEntry::id).orElse(null)),
                        new BrandSuggestion(
                                brand.map(CatalogEntry::name).orElse(null),
                                brand.map(CatalogEntry::id).orElse(null)),
                        new ModelSuggestion(
                                model.map(CatalogEntry::name).orElse(null),
                                model.map(CatalogEntry::id).orElse(null)),
                        serial,
                        voltage);
        ExistingDevice existing = matchExistingDevice(customerId, serial, brand, model);
        boolean serialOnOtherCustomer =
                serial != null && repository.serialExistsOnOtherCustomer(customerId, serial);
        return new Result(suggestion, existing, serialOnOtherCustomer);
    }

    /** Step 1 brand+model history, step 2 exact {@code name_key}, step 3 tokens. */
    private Optional<CatalogEntry> matchType(
            Optional<CatalogEntry> brand, Optional<CatalogEntry> model, String labelType) {
        if (brand.isPresent() && model.isPresent()) {
            Optional<CatalogEntry> fromHistory =
                    repository.findMostUsedType(brand.get().id(), model.get().id());
            if (fromHistory.isPresent()) {
                return fromHistory;
            }
        }
        if (labelType == null) {
            return Optional.empty();
        }
        Optional<CatalogEntry> exact = repository.findTypeByNameKey(CatalogName.nameKey(labelType));
        if (exact.isPresent()) {
            return exact;
        }
        return LabelTypeTokens.match(labelType, repository.findAllTypes());
    }

    private ExistingDevice matchExistingDevice(
            int customerId,
            String serial,
            Optional<CatalogEntry> brand,
            Optional<CatalogEntry> model) {
        List<CustomerDeviceSummaryResponse> devices =
                customerDeviceQueries.listByCustomer(customerId);
        if (devices.isEmpty()) {
            return new ExistingDevice(MATCH_NONE, List.of());
        }
        if (serial != null) {
            String key = normalizeSerial(serial);
            List<CustomerDeviceSummaryResponse> bySerial =
                    devices.stream()
                            .filter(d -> d.serialNumber() != null)
                            .filter(d -> normalizeSerial(d.serialNumber()).equals(key))
                            .toList();
            if (!bySerial.isEmpty()) {
                return new ExistingDevice(MATCH_SERIAL, candidates(customerId, bySerial));
            }
        }
        if (brand.isPresent() && model.isPresent()) {
            int brandId = brand.get().id();
            int modelId = model.get().id();
            List<CustomerDeviceSummaryResponse> byModel =
                    devices.stream()
                            .filter(d -> d.brandId() == brandId && d.modelId() == modelId)
                            .filter(d -> d.serialNumber() == null || d.serialNumber().isBlank())
                            .toList();
            if (!byModel.isEmpty()) {
                return new ExistingDevice(
                        MATCH_MODEL_WITHOUT_SERIAL, candidates(customerId, byModel));
            }
        }
        return new ExistingDevice(MATCH_NONE, List.of());
    }

    private List<Candidate> candidates(
            int customerId, List<CustomerDeviceSummaryResponse> devices) {
        Map<Integer, String> voltages = repository.findDeviceVoltages(customerId);
        return devices.stream()
                .sorted(Comparator.comparingInt(CustomerDeviceSummaryResponse::id))
                .map(d ->
                        new Candidate(
                                d.id(),
                                d.code(),
                                d.typeId(),
                                d.typeName(),
                                d.brandId(),
                                d.brandName(),
                                d.modelId(),
                                d.modelName(),
                                d.colors(),
                                d.label(),
                                d.serialNumber(),
                                voltages.get(d.id()),
                                d.disposed(),
                                d.hasOpenOrder(),
                                d.openOrderId()))
                .toList();
    }

    static String normalizeSerial(String serial) {
        return serial.trim().toLowerCase(Locale.ROOT);
    }

    static String canonicalVoltage(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(DeviceVoltage.values())
                .map(Enum::name)
                .filter(value::equals)
                .findFirst()
                .orElse(null);
    }
}

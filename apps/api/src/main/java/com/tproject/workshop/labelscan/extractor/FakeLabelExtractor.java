package com.tproject.workshop.labelscan.extractor;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Deterministic, network-free {@link LabelExtractor} for automated tests and E2E. The fixture is
 * selected by an ASCII marker appended to the image bytes ({@code WORKSHOP_LABEL_FIXTURE:<KEY>});
 * without a known marker it returns the {@code FULL} fixture.
 *
 * <p>Supported keys: {@code FULL}, {@code PARTIAL}, {@code LOW_CONFIDENCE}, {@code EMPTY}, {@code
 * BLURRY}, {@code GLARE}, {@code TOO_DARK}, {@code CUT_OFF}; {@code UNAVAILABLE} throws {@link
 * LabelExtractionUnavailableException}.
 */
public class FakeLabelExtractor implements LabelExtractor {

    public static final String MARKER = "WORKSHOP_LABEL_FIXTURE:";
    public static final String FIXTURE_HEADER = "X-Workshop-Label-Fixture";
    private static final String DEFAULT_KEY = "FULL";
    private static final String UNAVAILABLE_KEY = "UNAVAILABLE";
    private static final LabelExtractionTelemetry TELEMETRY =
            new LabelExtractionTelemetry("fake-label-extractor", 0L, 0, 0, 0L);

    private final Map<String, LabelExtractionResult> fixtures = fixtures();
    private final String configuredFixture;

    public FakeLabelExtractor() {
        this(null);
    }

    public FakeLabelExtractor(String configuredFixture) {
        this.configuredFixture = normalize(configuredFixture).orElse(null);
    }

    @Override
    public LabelExtractionResult extract(LabelImage image) {
        String key =
                headerFixture()
                        .or(() -> Optional.ofNullable(configuredFixture))
                        .or(() -> fixtureKey(image.imageBytes()))
                        .orElse(DEFAULT_KEY);
        if (UNAVAILABLE_KEY.equals(key)) {
            throw new LabelExtractionUnavailableException("Label extraction is unavailable");
        }
        return fixtures.getOrDefault(key, fixtures.get(DEFAULT_KEY));
    }

    private static Map<String, LabelExtractionResult> fixtures() {
        return Map.of(
                "FULL",
                        success(
                                "Brastemp",
                                "BRM54",
                                "Purificador de Água",
                                "SN-TESTE-0001",
                                "V127",
                                0.95),
                "PARTIAL",
                        new LabelExtractionResult(
                                ExtractedField.of("Brastemp", 0.92),
                                ExtractedField.empty(),
                                ExtractedField.empty(),
                                ExtractedField.empty(),
                                ExtractedField.empty(),
                                null,
                                TELEMETRY),
                "LOW_CONFIDENCE",
                        new LabelExtractionResult(
                                ExtractedField.of("Electrolux", 0.55),
                                ExtractedField.of("LEB20", 0.60),
                                ExtractedField.of("Purificador de Água", 0.70),
                                ExtractedField.empty(),
                                ExtractedField.of("V127", 0.50),
                                null,
                                TELEMETRY),
                "EMPTY", qualityIssue(null),
                "BLURRY", qualityIssue(LabelQualityIssue.BLURRY),
                "GLARE", qualityIssue(LabelQualityIssue.GLARE),
                "TOO_DARK", qualityIssue(LabelQualityIssue.TOO_DARK),
                "CUT_OFF", qualityIssue(LabelQualityIssue.CUT_OFF));
    }

    private static LabelExtractionResult success(
            String brand,
            String model,
            String labelType,
            String serialNumber,
            String voltage,
            double confidence) {
        return new LabelExtractionResult(
                ExtractedField.of(brand, confidence),
                ExtractedField.of(model, confidence),
                ExtractedField.of(labelType, confidence),
                ExtractedField.of(serialNumber, confidence),
                ExtractedField.of(voltage, confidence),
                null,
                TELEMETRY);
    }

    private static LabelExtractionResult qualityIssue(LabelQualityIssue issue) {
        return new LabelExtractionResult(
                ExtractedField.empty(),
                ExtractedField.empty(),
                ExtractedField.empty(),
                ExtractedField.empty(),
                ExtractedField.empty(),
                issue,
                TELEMETRY);
    }

    private static Optional<String> headerFixture() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return normalize(servletAttributes.getRequest().getHeader(FIXTURE_HEADER));
        }
        return Optional.empty();
    }

    private static Optional<String> normalize(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.trim().toUpperCase(Locale.ROOT));
    }

    private static Optional<String> fixtureKey(byte[] bytes) {
        byte[] marker = MARKER.getBytes(StandardCharsets.US_ASCII);
        for (int start = 0; start <= bytes.length - marker.length; start++) {
            if (!matches(bytes, start, marker)) {
                continue;
            }
            int keyStart = start + marker.length;
            int keyEnd = keyStart;
            while (keyEnd < bytes.length && isKeyByte(bytes[keyEnd])) {
                keyEnd++;
            }
            if (keyEnd > keyStart) {
                String key =
                        new String(bytes, keyStart, keyEnd - keyStart, StandardCharsets.US_ASCII)
                                .toUpperCase(Locale.ROOT);
                return Optional.of(key);
            }
        }
        return Optional.empty();
    }

    private static boolean matches(byte[] bytes, int offset, byte[] marker) {
        for (int i = 0; i < marker.length; i++) {
            if (bytes[offset + i] != marker[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean isKeyByte(byte value) {
        int c = value & 0xFF;
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '_';
    }
}

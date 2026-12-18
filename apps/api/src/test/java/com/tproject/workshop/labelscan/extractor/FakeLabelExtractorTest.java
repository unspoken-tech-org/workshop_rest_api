package com.tproject.workshop.labelscan.extractor;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FakeLabelExtractorTest {

    private final FakeLabelExtractor extractor = new FakeLabelExtractor();

    @Test
    void shouldReturnFullFixtureDeterministically_whenImageHasNoMarker() {
        LabelImage image =
                new LabelImage("any-image-bytes".getBytes(StandardCharsets.UTF_8), LabelImage.WEBP);

        LabelExtractionResult first = extractor.extract(image);
        LabelExtractionResult second = extractor.extract(image);

        assertThat(first).isEqualTo(second);
        assertThat(first.brand().value()).isEqualTo("Brastemp");
        assertThat(first.model().value()).isEqualTo("BRM54");
        assertThat(first.labelType().value()).isEqualTo("Purificador de Água");
        assertThat(first.serialNumber().value()).isEqualTo("SN-TESTE-0001");
        assertThat(first.voltage().value()).isEqualTo("V127");
        assertThat(first.qualityIssue()).isNull();
        assertThat(first.telemetry().llmModel()).isEqualTo("fake-label-extractor");
        assertThat(first.telemetry().latencyMs()).isZero();
        assertThat(first.telemetry().tokensIn()).isZero();
        assertThat(first.telemetry().tokensOut()).isZero();
        assertThat(first.telemetry().costMicros()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "BLURRY, BLURRY",
        "GLARE, GLARE",
        "TOO_DARK, TOO_DARK",
        "CUT_OFF, CUT_OFF",
        "EMPTY, ",
        "full, ",
        "unknown-key, "
    })
    void shouldSelectFixtureByMarker_whenMarkerIsPresent(
            String key, LabelQualityIssue expectedIssue) {
        byte[] marker =
                ("prefix " + FakeLabelExtractor.MARKER + key + " suffix")
                        .getBytes(StandardCharsets.US_ASCII);
        LabelImage image = new LabelImage(marker, LabelImage.JPEG);

        LabelExtractionResult result = extractor.extract(image);

        assertThat(result.qualityIssue()).isEqualTo(expectedIssue);
        if (expectedIssue != null) {
            assertThat(result.brand()).isEqualTo(ExtractedField.empty());
            assertThat(result.serialNumber()).isEqualTo(ExtractedField.empty());
        } else if ("full".equalsIgnoreCase(key) || "unknown-key".equals(key)) {
            assertThat(result.brand().value()).isEqualTo("Brastemp");
        } else {
            assertThat(result.brand()).isEqualTo(ExtractedField.empty());
        }
    }

    @Test
    void shouldReturnPartialAndLowConfidenceFixtures_whenMarked() {
        LabelExtractionResult partial =
                extractor.extract(marked(FakeLabelExtractor.MARKER + "PARTIAL"));
        LabelExtractionResult lowConfidence =
                extractor.extract(marked(FakeLabelExtractor.MARKER + "LOW_CONFIDENCE"));

        assertThat(partial.brand()).isEqualTo(ExtractedField.of("Brastemp", 0.92));
        assertThat(partial.model()).isEqualTo(ExtractedField.empty());
        assertThat(partial.qualityIssue()).isNull();

        assertThat(lowConfidence.brand()).isEqualTo(ExtractedField.of("Electrolux", 0.55));
        assertThat(lowConfidence.model().confidence()).isLessThan(0.8);
        assertThat(lowConfidence.voltage().value()).isEqualTo("V127");
    }

    private static LabelImage marked(String marker) {
        return new LabelImage(marker.getBytes(StandardCharsets.US_ASCII), LabelImage.WEBP);
    }
}

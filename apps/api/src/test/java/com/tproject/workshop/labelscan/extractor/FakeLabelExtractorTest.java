package com.tproject.workshop.labelscan.extractor;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.labelscan.LabelScanProperties;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class FakeLabelExtractorTest {

    private final FakeLabelExtractor extractor = new FakeLabelExtractor();

    @AfterEach
    void clearRequestAttributes() {
        RequestContextHolder.resetRequestAttributes();
    }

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

    @ParameterizedTest
    @ValueSource(strings = {"FULL", "BLURRY", "EMPTY", "PARTIAL", "LOW_CONFIDENCE"})
    void shouldSelectFixtureByHeader_whenFixtureHeaderIsPresent(String key) {
        withFixtureHeader("  " + key.toLowerCase() + "  ");

        assertFixture(key, extractor.extract(unmarked()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FULL", "BLURRY", "EMPTY", "PARTIAL", "LOW_CONFIDENCE"})
    void shouldSelectFixtureByConfiguredProperty_whenHeaderIsAbsent(String key) {
        FakeLabelExtractor configured = new FakeLabelExtractor(" " + key.toLowerCase() + " ");

        assertFixture(key, configured.extract(unmarked()));
    }

    @Test
    void shouldPreferHeaderOverConfiguredProperty() {
        withFixtureHeader("EMPTY");
        FakeLabelExtractor configured = new FakeLabelExtractor("BLURRY");

        LabelExtractionResult result =
                configured.extract(marked(FakeLabelExtractor.MARKER + "PARTIAL"));

        assertFixture("EMPTY", result);
    }

    @Test
    void shouldPreferConfiguredPropertyOverMarker() {
        FakeLabelExtractor configured = new FakeLabelExtractor("BLURRY");

        LabelExtractionResult result =
                configured.extract(marked(FakeLabelExtractor.MARKER + "PARTIAL"));

        assertFixture("BLURRY", result);
    }

    @Test
    void shouldPreferMarkerOverDefaultFull() {
        LabelExtractionResult result =
                extractor.extract(marked(FakeLabelExtractor.MARKER + "LOW_CONFIDENCE"));

        assertFixture("LOW_CONFIDENCE", result);
    }

    @Test
    void shouldFallBackToFull_whenOverrideKeyIsUnknown() {
        withFixtureHeader("NOT_A_FIXTURE");
        FakeLabelExtractor configured = new FakeLabelExtractor("ALSO_UNKNOWN");

        assertFixture("FULL", configured.extract(marked(FakeLabelExtractor.MARKER + "PARTIAL")));
    }

    @Test
    void shouldBindFakeFixtureFromProperties() {
        LabelScanProperties properties = new LabelScanProperties(100, false, null, " blurry ");

        assertThat(properties.fakeFixture()).isEqualTo("BLURRY");
        assertThat(new LabelScanProperties(100, false, null, null).fakeFixture()).isNull();
    }

    private static void withFixtureHeader(String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(FakeLabelExtractor.FIXTURE_HEADER, value);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static LabelImage unmarked() {
        return new LabelImage("any-image-bytes".getBytes(StandardCharsets.UTF_8), LabelImage.WEBP);
    }

    private static void assertFixture(String key, LabelExtractionResult result) {
        switch (key) {
            case "FULL" -> {
                assertThat(result.brand().value()).isEqualTo("Brastemp");
                assertThat(result.model().value()).isEqualTo("BRM54");
                assertThat(result.qualityIssue()).isNull();
            }
            case "PARTIAL" -> {
                assertThat(result.brand()).isEqualTo(ExtractedField.of("Brastemp", 0.92));
                assertThat(result.model()).isEqualTo(ExtractedField.empty());
                assertThat(result.qualityIssue()).isNull();
            }
            case "LOW_CONFIDENCE" -> {
                assertThat(result.brand()).isEqualTo(ExtractedField.of("Electrolux", 0.55));
                assertThat(result.model().confidence()).isLessThan(0.8);
                assertThat(result.voltage().value()).isEqualTo("V127");
            }
            case "EMPTY" -> {
                assertThat(result.brand()).isEqualTo(ExtractedField.empty());
                assertThat(result.qualityIssue()).isNull();
            }
            case "BLURRY" -> {
                assertThat(result.brand()).isEqualTo(ExtractedField.empty());
                assertThat(result.qualityIssue()).isEqualTo(LabelQualityIssue.BLURRY);
            }
            default -> throw new IllegalArgumentException("Unexpected fixture key: " + key);
        }
    }

    private static LabelImage marked(String marker) {
        return new LabelImage(marker.getBytes(StandardCharsets.US_ASCII), LabelImage.WEBP);
    }
}

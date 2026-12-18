package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.labelscan.extractor.ChatCompletionsLabelExtractor;
import com.tproject.workshop.labelscan.extractor.FakeLabelExtractor;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class LabelScanConfigTest {

    private final LabelExtractionConfig config = new LabelExtractionConfig();

    @Test
    void shouldUseFakeExtractor_whenModeIsFake() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "fake", null, null, null, null, null, null, null, null, null, null,
                                null, null, null),
                        null);

        assertThat(config.labelExtractor(properties, RestClient.builder()))
                .isInstanceOf(FakeLabelExtractor.class);
    }

    @Test
    void shouldUseHttpAdapter_whenModeIsHttpAndConfigurationIsComplete() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "http",
                                "https://extractor.example.test/v1",
                                "secret-key",
                                "vision-model",
                                null,
                                "none",
                                true,
                                false,
                                "workshop-api",
                                null,
                                null,
                                null,
                                null,
                                null),
                        null);

        assertThat(config.labelExtractor(properties, RestClient.builder()))
                .isInstanceOf(ChatCompletionsLabelExtractor.class);
    }

    @Test
    void shouldFailStartup_whenHttpModeIsIncomplete() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "http", null, null, null, null, null, null, null, null, null, null,
                                null, null, null),
                        null);

        assertThatThrownBy(() -> config.labelExtractor(properties, RestClient.builder()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Invalid app.label-scan configuration");
    }
}

package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class LabelScanPropertiesTest {

    private static final String PREFIX = "app.label-scan";

    @Test
    void shouldApplyDefaults_whenOptionalValuesAreMissing() {
        LabelScanProperties properties = new LabelScanProperties(null, null, null, null);

        assertThat(properties.dailyLimit()).isEqualTo(100);
        assertThat(properties.sampleCollectionEnabled()).isFalse();
        assertThat(properties.extractor().mode()).isEqualTo("http");
        assertThat(properties.extractor().timeout()).isEqualTo(Duration.ofSeconds(9));
        assertThat(properties.extractor().maxTokens()).isEqualTo(1200);
        assertThat(properties.extractor().maxAttempts()).isEqualTo(3);
        assertThat(properties.extractor().initialBackoff()).isEqualTo(Duration.ofMillis(500));
    }

    @Test
    void shouldBindPropertiesFromEnvironmentStyleKeys() {
        LabelScanProperties properties =
                bind(
                        Map.ofEntries(
                                Map.entry(PREFIX + ".daily-limit", "0"),
                                Map.entry(PREFIX + ".sample-collection-enabled", "true"),
                                Map.entry(PREFIX + ".fake-fixture", " low_confidence "),
                                Map.entry(PREFIX + ".extractor.mode", "fake"),
                                Map.entry(
                                        PREFIX + ".extractor.base-url",
                                        "https://extractor.example.test/v1/"),
                                Map.entry(PREFIX + ".extractor.api-key", "top-secret-key"),
                                Map.entry(PREFIX + ".extractor.model", "vision-model"),
                                Map.entry(PREFIX + ".extractor.timeout", "PT5S"),
                                Map.entry(PREFIX + ".extractor.reasoning-effort", "none"),
                                Map.entry(PREFIX + ".extractor.zdr", "true"),
                                Map.entry(PREFIX + ".extractor.training", "false"),
                                Map.entry(PREFIX + ".extractor.user-agent", "workshop-api"),
                                Map.entry(PREFIX + ".extractor.max-tokens", "900"),
                                Map.entry(PREFIX + ".extractor.max-attempts", "2"),
                                Map.entry(PREFIX + ".extractor.initial-backoff", "PT0.25S")));

        assertThat(properties.dailyLimit()).isZero();
        assertThat(properties.sampleCollectionEnabled()).isTrue();
        assertThat(properties.fakeFixture()).isEqualTo("LOW_CONFIDENCE");
        assertThat(properties.normalizedMode()).isEqualTo("fake");
        assertThat(properties.extractor().baseUrl()).isEqualTo("https://extractor.example.test/v1");
        assertThat(properties.extractor().apiKey()).isEqualTo("top-secret-key");
        assertThat(properties.extractor().model()).isEqualTo("vision-model");
        assertThat(properties.extractor().timeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.extractor().reasoningEffort()).isEqualTo("none");
        assertThat(properties.extractor().zdr()).isTrue();
        assertThat(properties.extractor().training()).isFalse();
        assertThat(properties.extractor().maxTokens()).isEqualTo(900);
        assertThat(properties.extractor().maxAttempts()).isEqualTo(2);
        assertThat(properties.extractor().initialBackoff()).isEqualTo(Duration.ofMillis(250));
    }

    @Test
    void shouldAllowFakeModeWithoutHttpConfiguration() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "FAKE", null, null, null, null, null, null, null, null, null, null,
                                null, null, null),
                        null);

        assertThat(properties.normalizedMode()).isEqualTo("fake");
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    @Test
    void shouldNameMissingHttpPropertiesWithoutLeakingApiKey() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "http",
                                "ftp://invalid",
                                "my-secret-key",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null),
                        null);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("base-url must be an http(s) URL")
                .hasMessageContaining("model is required")
                .hasMessageNotContaining("my-secret-key");
    }

    @Test
    void shouldRejectInvalidDailyLimitModeAndOptionalSettings() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        -1,
                        false,
                        new LabelScanProperties.Extractor(
                                "other",
                                null,
                                "key",
                                "model",
                                Duration.ZERO,
                                null,
                                null,
                                null,
                                null,
                                "x-session",
                                null,
                                null,
                                10,
                                Duration.ofMillis(-1)),
                        null);

        assertThatThrownBy(properties::validate)
                .hasMessageContaining("daily-limit must be zero or positive")
                .hasMessageContaining("extractor.mode must be http or fake");
    }

    @Test
    void shouldRejectIncompleteAndInvalidHttpSettings() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "http",
                                "https://extractor.example.test/v1",
                                "key with space",
                                "model",
                                Duration.ofSeconds(1),
                                "bad value",
                                true,
                                false,
                                "bad\nagent",
                                "x-session",
                                null,
                                0,
                                9,
                                Duration.ofMillis(-1)),
                        null);

        assertThatThrownBy(properties::validate)
                .hasMessageContaining("api-key must be a single-line value without spaces")
                .hasMessageContaining("max-tokens must be between 1 and 4096")
                .hasMessageContaining("max-attempts must be between 1 and 5")
                .hasMessageContaining("initial-backoff must be zero or positive")
                .hasMessageContaining("reasoning-effort must be a single line without spaces")
                .hasMessageContaining("user-agent must be a single line")
                .hasMessageContaining(
                        "session-header-name and session-header-value must be set together");
    }

    @Test
    void shouldMaskSecrets_whenConvertedToString() {
        LabelScanProperties properties =
                new LabelScanProperties(
                        100,
                        false,
                        new LabelScanProperties.Extractor(
                                "http",
                                "https://extractor.example.test/v1",
                                "super-secret-key",
                                "model",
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

        assertThat(properties.toString())
                .contains("apiKey=<set>")
                .doesNotContain("super-secret-key");
    }

    private static LabelScanProperties bind(Map<String, String> source) {
        return new Binder(new MapConfigurationPropertySource(source))
                .bind(PREFIX, Bindable.of(LabelScanProperties.class))
                .get();
    }
}

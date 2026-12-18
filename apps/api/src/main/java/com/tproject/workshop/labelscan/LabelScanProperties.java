package com.tproject.workshop.labelscan;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code app.label-scan.*}: daily limit, opt-in sample collection and the provider-agnostic
 * extraction adapter configuration.
 *
 * <p>The adapter runs in {@code http} mode by default and in {@code fake} mode when configured for
 * tests/E2E. {@code api-key} is a secret: in QA/PRD it arrives as a file through the configtree
 * import, never as a container environment variable. {@link #toString()} never prints it.
 */
@ConfigurationProperties(prefix = "app.label-scan")
public record LabelScanProperties(
        Integer dailyLimit,
        Boolean sampleCollectionEnabled,
        Extractor extractor,
        @DefaultValue("") String fakeFixture) {

    public static final int DEFAULT_DAILY_LIMIT = 100;
    public static final String MODE_HTTP = "http";
    public static final String MODE_FAKE = "fake";

    public LabelScanProperties {
        dailyLimit = Optional.ofNullable(dailyLimit).orElse(DEFAULT_DAILY_LIMIT);
        sampleCollectionEnabled =
                Optional.ofNullable(sampleCollectionEnabled).orElse(Boolean.FALSE);
        extractor = Optional.ofNullable(extractor).orElseGet(Extractor::defaults);
        fakeFixture =
                Optional.ofNullable(fakeFixture)
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .map(value -> value.toUpperCase(Locale.ROOT))
                        .orElse(null);
    }

    /** Fails fast, naming the missing/invalid properties (never their values). */
    void validate() {
        List<String> problems = new ArrayList<>();
        if (dailyLimit < 0) {
            problems.add("daily-limit must be zero or positive");
        }
        String mode = normalizedMode();
        if (!MODE_HTTP.equals(mode) && !MODE_FAKE.equals(mode)) {
            problems.add("extractor.mode must be http or fake");
        }
        if (MODE_HTTP.equals(mode)) {
            validateHttpExtractor(extractor, problems);
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "Invalid app.label-scan configuration: " + String.join("; ", problems));
        }
    }

    String normalizedMode() {
        return Optional.ofNullable(extractor.mode())
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .filter(value -> !value.isEmpty())
                .orElse(MODE_HTTP);
    }

    private static void validateHttpExtractor(Extractor extractor, List<String> problems) {
        if (extractor.baseUrl() == null) {
            problems.add("extractor.base-url is required");
        } else if (!isHttpUri(extractor.baseUrl())) {
            problems.add("extractor.base-url must be an http(s) URL");
        }
        if (extractor.model() == null) {
            problems.add("extractor.model is required");
        }
        if (extractor.apiKey() == null) {
            problems.add("extractor.api-key is required");
        } else if (hasWhitespace(extractor.apiKey())) {
            problems.add("extractor.api-key must be a single-line value without spaces");
        }
        if (extractor.timeout() == null || !extractor.timeout().isPositive()) {
            problems.add("extractor.timeout must be positive");
        }
        if (extractor.maxTokens() == null
                || extractor.maxTokens() <= 0
                || extractor.maxTokens() > 4096) {
            problems.add("extractor.max-tokens must be between 1 and 4096");
        }
        if (extractor.maxAttempts() == null
                || extractor.maxAttempts() < 1
                || extractor.maxAttempts() > 5) {
            problems.add("extractor.max-attempts must be between 1 and 5");
        }
        if (extractor.initialBackoff() == null || extractor.initialBackoff().isNegative()) {
            problems.add("extractor.initial-backoff must be zero or positive");
        }
        if (extractor.userAgent() != null && hasLineBreak(extractor.userAgent())) {
            problems.add("extractor.user-agent must be a single line");
        }
        if (extractor.reasoningEffort() != null && hasWhitespace(extractor.reasoningEffort())) {
            problems.add("extractor.reasoning-effort must be a single line without spaces");
        }
        boolean hasSessionHeaderName = extractor.sessionHeaderName() != null;
        boolean hasSessionHeaderValue = extractor.sessionHeaderValue() != null;
        if (hasSessionHeaderName != hasSessionHeaderValue) {
            problems.add(
                    "extractor.session-header-name and session-header-value must be set together");
        }
        if (hasSessionHeaderName
                && !Pattern.matches("[A-Za-z0-9-]{1,64}", extractor.sessionHeaderName())) {
            problems.add("extractor.session-header-name must contain only letters, digits and -");
        }
        if (hasSessionHeaderValue && hasLineBreak(extractor.sessionHeaderValue())) {
            problems.add("extractor.session-header-value must be a single line");
        }
    }

    private static boolean isHttpUri(String value) {
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null
                    && ("http".equalsIgnoreCase(uri.getScheme())
                            || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean hasWhitespace(String value) {
        return value.chars().anyMatch(Character::isWhitespace);
    }

    private static boolean hasLineBreak(String value) {
        return value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
    }

    @Override
    public String toString() {
        return "LabelScanProperties[dailyLimit=%s, sampleCollectionEnabled=%s, extractor=%s, fakeFixture=%s]"
                .formatted(dailyLimit, sampleCollectionEnabled, extractor, fakeFixture);
    }

    /** Extraction adapter configuration. Provider/model switching is configuration only. */
    public record Extractor(
            String mode,
            String baseUrl,
            String apiKey,
            String model,
            Duration timeout,
            String reasoningEffort,
            Boolean zdr,
            Boolean training,
            String userAgent,
            String sessionHeaderName,
            String sessionHeaderValue,
            Integer maxTokens,
            Integer maxAttempts,
            Duration initialBackoff) {

        public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(9);
        public static final Duration DEFAULT_INITIAL_BACKOFF = Duration.ofMillis(500);
        public static final int DEFAULT_MAX_TOKENS = 1200;
        public static final int DEFAULT_MAX_ATTEMPTS = 3;

        public Extractor {
            mode =
                    Optional.ofNullable(trimToNull(mode))
                            .map(value -> value.toLowerCase(Locale.ROOT))
                            .orElse(MODE_HTTP);
            baseUrl = stripTrailingSlash(trimToNull(baseUrl));
            apiKey = trimOuterWhitespace(apiKey);
            model = trimToNull(model);
            timeout = Optional.ofNullable(timeout).orElse(DEFAULT_TIMEOUT);
            reasoningEffort = trimToNull(reasoningEffort);
            userAgent = trimToNull(userAgent);
            sessionHeaderName = trimToNull(sessionHeaderName);
            sessionHeaderValue = trimToNull(sessionHeaderValue);
            maxTokens = Optional.ofNullable(maxTokens).orElse(DEFAULT_MAX_TOKENS);
            maxAttempts = Optional.ofNullable(maxAttempts).orElse(DEFAULT_MAX_ATTEMPTS);
            initialBackoff = Optional.ofNullable(initialBackoff).orElse(DEFAULT_INITIAL_BACKOFF);
        }

        static Extractor defaults() {
            return new Extractor(
                    MODE_HTTP,
                    null,
                    null,
                    null,
                    DEFAULT_TIMEOUT,
                    "none",
                    Boolean.TRUE,
                    Boolean.FALSE,
                    "workshop-api",
                    null,
                    null,
                    DEFAULT_MAX_TOKENS,
                    DEFAULT_MAX_ATTEMPTS,
                    DEFAULT_INITIAL_BACKOFF);
        }

        @Override
        public String toString() {
            return "Extractor[mode=%s, baseUrl=%s, apiKey=%s, model=%s, timeout=%s, reasoningEffort=%s, zdr=%s, training=%s, userAgent=%s, sessionHeaderName=%s, sessionHeaderValue=%s, maxTokens=%s, maxAttempts=%s, initialBackoff=%s]"
                    .formatted(
                            mode,
                            baseUrl,
                            apiKey == null ? "<unset>" : "<set>",
                            model,
                            timeout,
                            reasoningEffort,
                            zdr,
                            training,
                            userAgent,
                            sessionHeaderName,
                            sessionHeaderValue == null ? "<unset>" : "<set>",
                            maxTokens,
                            maxAttempts,
                            initialBackoff);
        }

        private static String trimToNull(String value) {
            return Optional.ofNullable(value)
                    .map(String::trim)
                    .filter(v -> !v.isEmpty())
                    .orElse(null);
        }

        private static String trimOuterWhitespace(String value) {
            return Optional.ofNullable(value)
                    .map(String::trim)
                    .filter(v -> !v.isEmpty())
                    .orElse(null);
        }

        private static String stripTrailingSlash(String value) {
            if (value == null) {
                return null;
            }
            int end = value.length();
            while (end > 0 && value.charAt(end - 1) == '/') {
                end--;
            }
            return value.substring(0, end);
        }
    }
}

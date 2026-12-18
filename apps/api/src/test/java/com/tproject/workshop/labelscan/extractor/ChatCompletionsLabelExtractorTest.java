package com.tproject.workshop.labelscan.extractor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import com.tproject.workshop.labelscan.LabelScanProperties;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class ChatCompletionsLabelExtractorTest {

    private static final String BASE_URL = "http://extractor.test/v1";
    private static final String ENDPOINT = BASE_URL + "/chat/completions";
    private static final String API_KEY = "sk-test-secret-key-123";
    private static final String SESSION_HEADER = "x-session-id";
    private static final String SESSION_VALUE = "session-abc";
    private static final byte[] IMAGE_BYTES =
            "fake-label-image-bytes".getBytes(StandardCharsets.UTF_8);
    private static final String IMAGE_BASE64 = Base64.getEncoder().encodeToString(IMAGE_BYTES);
    private static final LabelImage LABEL_IMAGE = new LabelImage(IMAGE_BYTES, LabelImage.WEBP);
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static final String FULL_EXTRACTION =
            """
            {
              "brand": {"value": "Brastemp", "confidence": 0.98},
              "model": {"value": "BRM54", "confidence": 0.97},
              "labelType": {"value": "Purificador de Água", "confidence": 0.95},
              "serialNumber": {"value": "SN-12345", "confidence": 0.91},
              "voltage": {"value": "V127", "confidence": 0.93},
              "qualityIssue": null
            }
            """;

    private MockRestServiceServer server;
    private ChatCompletionsLabelExtractor extractor;
    private final List<Duration> sleeps = new ArrayList<>();
    private final List<Duration> remainingTimeouts = new ArrayList<>();
    private final AtomicLong nano = new AtomicLong(0);

    @Test
    void shouldParseStrictJsonSchemaResponse_whenProviderReturnsValidJson() {
        createExtractor(defaultExtractor(BASE_URL + "/", 800));
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    assertThat(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION))
                            .isEqualTo("Bearer " + API_KEY);
                    assertThat(request.getHeaders().getFirst(HttpHeaders.USER_AGENT))
                            .isEqualTo("workshop-test-agent");
                    assertThat(request.getHeaders().getFirst(SESSION_HEADER))
                            .isEqualTo(SESSION_VALUE);
                    assertRequestBody(((MockClientHttpRequest) request).getBodyAsString());
                })
                .andRespond(withSuccess(chatResponse(FULL_EXTRACTION), MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.brand()).isEqualTo(ExtractedField.of("Brastemp", 0.98));
        assertThat(result.model()).isEqualTo(ExtractedField.of("BRM54", 0.97));
        assertThat(result.labelType()).isEqualTo(ExtractedField.of("Purificador de Água", 0.95));
        assertThat(result.serialNumber()).isEqualTo(ExtractedField.of("SN-12345", 0.91));
        assertThat(result.voltage()).isEqualTo(ExtractedField.of("V127", 0.93));
        assertThat(result.qualityIssue()).isNull();
        assertThat(result.telemetry().llmModel()).isEqualTo("vision-model-returned");
        assertThat(result.telemetry().latencyMs()).isNotNegative();
        assertThat(result.telemetry().tokensIn()).isEqualTo(1533);
        assertThat(result.telemetry().tokensOut()).isEqualTo(130);
        assertThat(result.telemetry().costMicros()).isEqualTo(160L);
        assertThat(remainingTimeouts).containsExactly(Duration.ofSeconds(9));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0000000000000000", "0000-0000", "XXXXXXXX", "---"})
    void shouldDiscardDegenerateSerialNumber_whenExtractingLabel(String serial) {
        createExtractor(defaultExtractor(BASE_URL, 800));
        String response =
                chatResponse(
                        """
                        {
                          "brand": {"value": "Brastemp", "confidence": 0.9},
                          "model": {"value": "BRM54", "confidence": 0.9},
                          "labelType": {"value": "Purificador de Água", "confidence": 0.9},
                          "serialNumber": {"value": "%s", "confidence": 0.8},
                          "voltage": {"value": "V127", "confidence": 0.9},
                          "qualityIssue": null
                        }
                        """
                                .formatted(serial));
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.serialNumber().value()).isNull();
        assertThat(result.serialNumber().confidence()).isZero();
        assertThat(result.model()).isEqualTo(ExtractedField.of("BRM54", 0.9));
        server.verify();
    }

    @Test
    void shouldPreserveValidSerialNumber_whenExtractingLabel() {
        createExtractor(defaultExtractor(BASE_URL, 800));
        String response =
                chatResponse(
                        """
                        {
                          "brand": {"value": "Brastemp", "confidence": 0.9},
                          "model": {"value": "BRM54", "confidence": 0.9},
                          "labelType": {"value": "Purificador de Água", "confidence": 0.9},
                          "serialNumber": {"value": "0083978-18A01", "confidence": 0.9},
                          "voltage": {"value": "V127", "confidence": 0.9},
                          "qualityIssue": null
                        }
                        """);
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.serialNumber()).isEqualTo(ExtractedField.of("0083978-18A01", 0.9));
        server.verify();
    }

    @Test
    void shouldParseMarkdownFencedFallbackJson_andNormalizeInvalidVoltageToNull() {
        createExtractor(defaultExtractor(BASE_URL, 800));
        String fallback =
                """
                ```json
                {
                  "brand": {"value": "Electrolux", "confidence": 0.9},
                  "model": {"value": "LEB20", "confidence": 0.85},
                  "labelType": {"value": "Purificador de Água", "confidence": 0.8},
                  "serialNumber": {"value": "SN-999", "confidence": 0.75},
                  "voltage": {"value": "110V", "confidence": 0.9},
                  "qualityIssue": null
                }
                ```
                """;
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(chatResponse(fallback), MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.brand()).isEqualTo(ExtractedField.of("Electrolux", 0.9));
        assertThat(result.voltage()).isEqualTo(ExtractedField.empty());
        server.verify();
    }

    @Test
    void shouldParseQualityIssueAndMissingFields_whenProviderReturnsPlainJson() {
        createExtractor(defaultExtractor(BASE_URL, 800));
        String partial =
                """
                {
                  "brand": {"value": "Brastemp", "confidence": 0.9},
                  "qualityIssue": "GLARE"
                }
                """;
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(chatResponse(partial), MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.brand()).isEqualTo(ExtractedField.of("Brastemp", 0.9));
        assertThat(result.model()).isEqualTo(ExtractedField.empty());
        assertThat(result.serialNumber()).isEqualTo(ExtractedField.empty());
        assertThat(result.qualityIssue()).isEqualTo(LabelQualityIssue.GLARE);
        server.verify();
    }

    @Test
    void shouldOmitOptionalFieldsAndSessionHeader_whenNotConfigured() {
        LabelScanProperties.Extractor properties =
                new LabelScanProperties.Extractor(
                        "http",
                        BASE_URL,
                        API_KEY,
                        "vision-model",
                        Duration.ofSeconds(9),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        800,
                        1,
                        Duration.ofMillis(10));
        createExtractor(properties);
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    assertThat(request.getHeaders().getFirst(SESSION_HEADER)).isNull();
                    assertThat(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION))
                            .isEqualTo("Bearer " + API_KEY);
                    JsonNode json = readJson(((MockClientHttpRequest) request).getBodyAsString());
                    assertThat(json.has("reasoning_effort")).isFalse();
                    assertThat(json.has("zdr")).isFalse();
                    assertThat(json.has("training")).isFalse();
                })
                .andRespond(withSuccess(chatResponse(FULL_EXTRACTION), MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.brand().value()).isEqualTo("Brastemp");
        server.verify();
    }

    @Test
    void shouldThrowUnavailable_whenProviderReturnsMalformedJson() {
        createExtractor(defaultExtractor(BASE_URL, 800));
        String malformed = "this is not json {broken-sentinel";
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(chatResponse(malformed), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> extractor.extract(LABEL_IMAGE))
                .isInstanceOf(LabelExtractionUnavailableException.class)
                .hasMessageNotContaining("broken-sentinel")
                .hasMessageNotContaining(API_KEY)
                .hasMessageNotContaining(IMAGE_BASE64);
        server.verify();
    }

    @Test
    void shouldRetryTransient503And429_whenProviderRecovers() throws Exception {
        createExtractor(defaultExtractor(BASE_URL, 800));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(chatResponse(FULL_EXTRACTION), MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.brand().value()).isEqualTo("Brastemp");
        assertThat(sleeps).containsExactly(Duration.ofMillis(10), Duration.ofMillis(20));
        assertThat(remainingTimeouts).hasSize(3);
        server.verify();
    }

    @Test
    void shouldRetryTransientTimeout_whenProviderRecovers() {
        createExtractor(defaultExtractor(BASE_URL, 800));
        server.expect(requestTo(ENDPOINT))
                .andRespond(request -> {
                    throw new ResourceAccessException("Socket timed out");
                });
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(chatResponse(FULL_EXTRACTION), MediaType.APPLICATION_JSON));

        LabelExtractionResult result = extractor.extract(LABEL_IMAGE);

        assertThat(result.model().value()).isEqualTo("BRM54");
        assertThat(sleeps).containsExactly(Duration.ofMillis(10));
        server.verify();
    }

    @Test
    void shouldThrowUnavailable_whenTransientErrorsExhaustAttempts() {
        createExtractor(defaultExtractor(BASE_URL, 800));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> extractor.extract(LABEL_IMAGE))
                .isInstanceOf(LabelExtractionUnavailableException.class)
                .hasMessage("Label extraction is unavailable");
        assertThat(sleeps).containsExactly(Duration.ofMillis(10), Duration.ofMillis(20));
        server.verify();
    }

    @Test
    void shouldStopRetrying_whenTimeoutBudgetIsExhausted() {
        createExtractor(
                new LabelScanProperties.Extractor(
                        "http",
                        BASE_URL,
                        API_KEY,
                        "vision-model",
                        Duration.ofMillis(100),
                        "none",
                        true,
                        false,
                        "workshop-test-agent",
                        SESSION_HEADER,
                        SESSION_VALUE,
                        800,
                        5,
                        Duration.ofMillis(60)));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> extractor.extract(LABEL_IMAGE))
                .isInstanceOf(LabelExtractionUnavailableException.class);
        assertThat(sleeps).containsExactly(Duration.ofMillis(60));
        assertThat(remainingTimeouts).hasSize(2);
        server.verify();
    }

    @Test
    void shouldBoundWholeAttemptByTotalBudget_whenProviderDripsTheResponseSlowly()
            throws Exception {
        HttpServer slow = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        slow.createContext(
                "/v1/chat/completions",
                exchange -> {
                    exchange.sendResponseHeaders(200, 0);
                    try (OutputStream body = exchange.getResponseBody()) {
                        for (int i = 0; i < 40; i++) {
                            body.write(' ');
                            body.flush();
                            Thread.sleep(100);
                        }
                    } catch (InterruptedException | IOException e) {
                        Thread.currentThread().interrupt();
                    }
                });
        slow.start();
        try {
            String baseUrl = "http://127.0.0.1:" + slow.getAddress().getPort() + "/v1";
            ChatCompletionsLabelExtractor realClock =
                    new ChatCompletionsLabelExtractor(
                            new LabelScanProperties.Extractor(
                                    "http",
                                    baseUrl,
                                    API_KEY,
                                    "vision-model",
                                    Duration.ofMillis(400),
                                    "none",
                                    true,
                                    false,
                                    null,
                                    null,
                                    null,
                                    800,
                                    1,
                                    Duration.ZERO),
                            RestClient.builder());
            long started = System.nanoTime();

            assertThatThrownBy(() -> realClock.extract(LABEL_IMAGE))
                    .isInstanceOf(LabelExtractionUnavailableException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - started))
                    .isLessThan(Duration.ofMillis(1500));
        } finally {
            slow.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403})
    void shouldFailImmediatelyWithZeroRetries_whenStatusIsNonRetryable(int status) {
        createExtractor(defaultExtractor(BASE_URL, 800));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> extractor.extract(LABEL_IMAGE))
                .isInstanceOf(LabelExtractionUnavailableException.class)
                .hasMessage("Label extraction request was rejected");
        assertThat(sleeps).isEmpty();
        assertThat(remainingTimeouts).hasSize(1);
        server.verify();
    }

    @Test
    void shouldNotLogImageApiKeyOrProviderBody_whenRequestFails(CapturedOutput output) {
        createExtractor(defaultExtractor(BASE_URL, 800, 1));
        String providerBody = "provider-internal-body-sentinel";
        server.expect(requestTo(ENDPOINT))
                .andRespond(
                        withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                                .body(providerBody)
                                .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> extractor.extract(LABEL_IMAGE))
                .isInstanceOf(LabelExtractionUnavailableException.class)
                .hasMessageNotContaining(providerBody)
                .hasMessageNotContaining(API_KEY)
                .hasMessageNotContaining(IMAGE_BASE64);
        assertThat(output.getAll())
                .doesNotContain(IMAGE_BASE64)
                .doesNotContain(API_KEY)
                .doesNotContain(providerBody)
                .doesNotContain("fake-label-image-bytes");
        server.verify();
    }

    @Test
    void shouldNotLogExtractedText_whenResponseIsMalformed(CapturedOutput output) {
        createExtractor(defaultExtractor(BASE_URL, 800));
        String content = "SENSITIVE-EXTRACTED-TEXT-BROKEN {";
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(chatResponse(content), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> extractor.extract(LABEL_IMAGE))
                .isInstanceOf(LabelExtractionUnavailableException.class);
        assertThat(output.getAll()).doesNotContain("SENSITIVE-EXTRACTED-TEXT-BROKEN");
    }

    private void createExtractor(LabelScanProperties.Extractor properties) {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        extractor =
                new ChatCompletionsLabelExtractor(
                        properties,
                        remaining -> {
                            remainingTimeouts.add(remaining);
                            return client;
                        },
                        duration -> {
                            sleeps.add(duration);
                            nano.addAndGet(duration.toNanos());
                        },
                        nano::get);
    }

    private static LabelScanProperties.Extractor defaultExtractor(String baseUrl, int maxTokens) {
        return defaultExtractor(baseUrl, maxTokens, 3);
    }

    private static LabelScanProperties.Extractor defaultExtractor(
            String baseUrl, int maxTokens, int maxAttempts) {
        return new LabelScanProperties.Extractor(
                "http",
                baseUrl,
                API_KEY,
                "vision-model",
                Duration.ofSeconds(9),
                "none",
                true,
                false,
                "workshop-test-agent",
                SESSION_HEADER,
                SESSION_VALUE,
                maxTokens,
                maxAttempts,
                Duration.ofMillis(10));
    }

    private static void assertRequestBody(String body) {
        JsonNode json = readJson(body);
        assertThat(json.get("model").asText()).isEqualTo("vision-model");
        assertThat(json.get("temperature").asInt()).isZero();
        assertThat(json.get("max_tokens").asInt()).isEqualTo(800);
        assertThat(json.get("reasoning_effort").asText()).isEqualTo("none");
        assertThat(json.get("zdr").asBoolean()).isTrue();
        assertThat(json.get("training").asBoolean()).isFalse();

        JsonNode responseFormat = json.get("response_format");
        assertThat(responseFormat.get("type").asText()).isEqualTo("json_schema");
        JsonNode jsonSchema = responseFormat.get("json_schema");
        assertThat(jsonSchema.get("strict").asBoolean()).isTrue();
        JsonNode schema = jsonSchema.get("schema");
        assertThat(schema.get("type").asText()).isEqualTo("object");
        assertThat(schema.get("additionalProperties").asBoolean()).isFalse();
        assertThat(schema.get("required"))
                .extracting(JsonNode::asText)
                .containsExactly(
                        "brand", "model", "labelType", "serialNumber", "voltage", "qualityIssue");
        assertThat(
                        schema.get("properties")
                                .get("voltage")
                                .get("properties")
                                .get("value")
                                .get("enum"))
                .extracting(JsonNode::asText)
                .contains("V127", "V220", "BIVOLT", "BATTERY_DC");
        assertThat(schema.get("properties").get("brand").get("additionalProperties").asBoolean())
                .isFalse();

        JsonNode messages = json.get("messages");
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).get("role").asText()).isEqualTo("system");
        assertThat(messages.get(0).get("content").asText())
                .isEqualTo(ChatCompletionsLabelExtractor.FIXED_PROMPT);
        JsonNode userContent = messages.get(1).get("content");
        assertThat(userContent).hasSize(2);
        assertThat(userContent.get(0).get("text").asText())
                .isEqualTo("Extraia os dados da etiqueta na imagem.");
        assertThat(userContent.get(1).get("image_url").get("url").asText())
                .isEqualTo("data:image/webp;base64," + IMAGE_BASE64);

        assertThat(json.fieldNames())
                .toIterable()
                .containsExactlyInAnyOrder(
                        "model",
                        "temperature",
                        "max_tokens",
                        "reasoning_effort",
                        "zdr",
                        "training",
                        "response_format",
                        "messages");
        assertThat(body).doesNotContain("customerId", "CPF", "phone", "address", "12345678900");
    }

    private static String chatResponse(String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content);
        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        choice.put("message", message);
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", 1533);
        usage.put("completion_tokens", 130);
        usage.put("cost", new BigDecimal("0.00016"));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("model", "vision-model-returned");
        root.put("choices", List.of(choice));
        root.put("usage", usage);
        try {
            return MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode readJson(String body) {
        try {
            return MAPPER.readTree(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}

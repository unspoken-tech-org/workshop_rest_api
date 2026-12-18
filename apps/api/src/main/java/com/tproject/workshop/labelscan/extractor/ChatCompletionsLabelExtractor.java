package com.tproject.workshop.labelscan.extractor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.tproject.workshop.labelscan.LabelScanProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Provider-agnostic adapter for a chat-completions vision endpoint ({@code POST
 * {baseUrl}/chat/completions}). It sends only the image (as a data URL) and a fixed prompt, uses a
 * strict JSON Schema response, validates the returned JSON in Java, retries only transient failures
 * within the total timeout budget and never logs image bytes, credentials or extracted text.
 */
@Slf4j
public class ChatCompletionsLabelExtractor implements LabelExtractor {

    static final String CHAT_COMPLETIONS_PATH = "/chat/completions";
    static final String FIXED_PROMPT =
            """
            Você extrai dados de etiquetas de eletrodomésticos e eletrônicos em português do Brasil.
            Responda SOMENTE com um objeto JSON no schema solicitado, sem texto extra.
            Regras:
            - Extraia somente brand, model, labelType, serialNumber e voltage.
            - NÃO extraia lote (lot), código do produto (productCode) nem potência (powerWatts).
            - Nunca complete um campo de memória, por inferência de catálogo ou conhecimento prévio. Se o campo não estiver visível ou legível na etiqueta, use value null e confidence 0.
            - labelType é o tipo do aparelho em português; traduza o texto da etiqueta para português quando estiver em outro idioma (ex.: "Water Flosser" -> "Irrigador Oral").
            - voltage deve ser um destes valores: "V127" (110/115/127V), "V220" (220/230V), "BIVOLT" (Bivolt/127-220V), "BATTERY_DC" (pilha/bateria/DC); se ambíguo, use null.
            - serialNumber: copie o número de série caractere por caractere (incluindo letras e hífens) somente quando estiver claramente legível na etiqueta (ex.: "S/N", "N° Série"); nunca complete com zeros ou placeholders e nunca use código de barras/EAN, selo INMETRO ou lote; se estiver ilegível ou ausente, retorne value null e confidence 0.
            - qualityIssue deve ser null quando a etiqueta estiver legível, ou "BLURRY" (tremida/borrada), "GLARE" (reflexo), "TOO_DARK" (escura demais) ou "CUT_OFF" (cortada/incompleta).
            - confidence é um número entre 0 e 1 para cada campo, baseado apenas na legibilidade do valor na imagem.
            - Se a imagem não contiver etiqueta legível, retorne todos os values null e qualityIssue conforme o problema.
            """;

    private static final String USER_TEXT = "Extraia os dados da etiqueta na imagem.";
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static final Set<String> VALID_VOLTAGES =
            Set.of("V127", "V220", "BIVOLT", "BATTERY_DC");
    private static final ExecutorService ATTEMPT_EXECUTOR =
            Executors.newVirtualThreadPerTaskExecutor();
    private static final BigDecimal MICROS_PER_UNIT = new BigDecimal("1000000");

    private final LabelScanProperties.Extractor properties;
    private final RestClientFactory clientFactory;
    private final Sleeper sleeper;
    private final LongSupplier nanoTime;
    private final URI endpoint;

    /** Production constructor: builds a RestClient per attempt bounded by the remaining budget. */
    public ChatCompletionsLabelExtractor(
            LabelScanProperties.Extractor properties, RestClient.Builder restClientBuilder) {
        this(
                properties,
                remaining -> productionClient(properties, restClientBuilder, remaining),
                Thread::sleep,
                System::nanoTime);
    }

    ChatCompletionsLabelExtractor(
            LabelScanProperties.Extractor properties,
            RestClientFactory clientFactory,
            Sleeper sleeper,
            LongSupplier nanoTime) {
        this.properties = properties;
        this.clientFactory = clientFactory;
        this.sleeper = sleeper;
        this.nanoTime = nanoTime;
        this.endpoint = URI.create(properties.baseUrl() + CHAT_COMPLETIONS_PATH);
    }

    @Override
    public LabelExtractionResult extract(LabelImage image) {
        Duration timeout = properties.timeout();
        long startedNanos = nanoTime.getAsLong();
        long deadlineNanos = startedNanos + timeout.toNanos();
        int maxAttempts = properties.maxAttempts();
        int attempt = 0;
        while (attempt < maxAttempts) {
            long remainingNanos = deadlineNanos - nanoTime.getAsLong();
            if (remainingNanos <= 0) {
                break;
            }
            attempt++;
            try {
                String responseBody = sendWithinBudget(image, remainingNanos);
                return parseResponse(responseBody, startedNanos);
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (!isTransientStatus(status)) {
                    log.warn(
                            "Label extraction rejected with non-retryable status {} (attempt={})",
                            status,
                            attempt);
                    throw new LabelExtractionUnavailableException(
                            "Label extraction request was rejected");
                }
                log.warn(
                        "Label extraction transient failure (status={}, attempt={}/{})",
                        status,
                        attempt,
                        maxAttempts);
            } catch (RestClientException | AttemptTimedOutException e) {
                log.warn(
                        "Label extraction transient network failure (attempt={}/{})",
                        attempt,
                        maxAttempts);
            }
            if (attempt >= maxAttempts) {
                break;
            }
            Duration backoff = backoffBeforeNextAttempt(attempt);
            long remainingAfter = deadlineNanos - nanoTime.getAsLong();
            if (remainingAfter <= 0 || backoff.toNanos() >= remainingAfter) {
                break;
            }
            try {
                sleeper.sleep(backoff);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LabelExtractionUnavailableException("Label extraction was interrupted");
            }
        }
        log.warn("Label extraction unavailable after {} attempt(s)", attempt);
        throw unavailable();
    }

    /**
     * Runs one attempt bounded by the remaining budget as a whole (connect, headers and body): a
     * slow-dripping response cannot outlive the deadline, as socket read timeouts alone allow.
     */
    private String sendWithinBudget(LabelImage image, long remainingNanos) {
        RestClient client = clientFactory.create(Duration.ofNanos(remainingNanos));
        CompletableFuture<String> call =
                CompletableFuture.supplyAsync(() -> send(image, client), ATTEMPT_EXECUTOR);
        try {
            return call.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            throw new AttemptTimedOutException();
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new LabelExtractionUnavailableException("Label extraction was interrupted");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw unavailable();
        }
    }

    /** One attempt exceeded the remaining total budget. */
    private static final class AttemptTimedOutException extends RuntimeException {
        AttemptTimedOutException() {
            super("Label extraction attempt exceeded the total budget", null, false, false);
        }
    }

    private String send(LabelImage image, RestClient client) {
        byte[] bytes = image.imageBytes();
        String body = serializeRequestBody(image, bytes);
        RestClient.RequestBodySpec request =
                client.post()
                        .uri(endpoint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON);
        if (properties.apiKey() != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey());
        }
        if (properties.userAgent() != null) {
            request.header(HttpHeaders.USER_AGENT, properties.userAgent());
        }
        if (properties.sessionHeaderName() != null && properties.sessionHeaderValue() != null) {
            request.header(properties.sessionHeaderName(), properties.sessionHeaderValue());
        }
        return request.body(body).retrieve().body(String.class);
    }

    private String serializeRequestBody(LabelImage image, byte[] bytes) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.model());
        payload.put("temperature", 0);
        payload.put("max_tokens", properties.maxTokens());
        if (properties.reasoningEffort() != null) {
            payload.put("reasoning_effort", properties.reasoningEffort());
        }
        if (properties.zdr() != null) {
            payload.put("zdr", properties.zdr());
        }
        if (properties.training() != null) {
            payload.put("training", properties.training());
        }
        payload.put("response_format", responseFormat());
        payload.put("messages", messages(image, bytes));
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new LabelExtractionUnavailableException(
                    "Could not build label extraction request");
        }
    }

    private static List<Map<String, Object>> messages(LabelImage image, byte[] bytes) {
        String dataUrl =
                "data:"
                        + image.mediaType()
                        + ";base64,"
                        + Base64.getEncoder().encodeToString(bytes);
        Map<String, Object> systemMessage = Map.of("role", "system", "content", FIXED_PROMPT);
        List<Map<String, Object>> userContent =
                List.of(
                        Map.of("type", "text", "text", USER_TEXT),
                        Map.of("type", "image_url", "image_url", Map.of("url", dataUrl)));
        Map<String, Object> userMessage = Map.of("role", "user", "content", userContent);
        return List.of(systemMessage, userMessage);
    }

    private static Map<String, Object> responseFormat() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        schema.put(
                "required",
                List.of("brand", "model", "labelType", "serialNumber", "voltage", "qualityIssue"));
        Map<String, Object> properties = new LinkedHashMap<>();
        for (String fieldName : List.of("brand", "model", "labelType", "serialNumber")) {
            properties.put(fieldName, stringFieldSchema());
        }
        properties.put("voltage", voltageFieldSchema());
        properties.put("qualityIssue", qualityIssueSchema());
        schema.put("properties", properties);
        Map<String, Object> jsonSchema = new LinkedHashMap<>();
        jsonSchema.put("name", "label_extraction");
        jsonSchema.put("strict", true);
        jsonSchema.put("schema", schema);
        Map<String, Object> responseFormat = new LinkedHashMap<>();
        responseFormat.put("type", "json_schema");
        responseFormat.put("json_schema", jsonSchema);
        return responseFormat;
    }

    private static Map<String, Object> stringFieldSchema() {
        return Map.of(
                "type",
                "object",
                "additionalProperties",
                false,
                "required",
                List.of("value", "confidence"),
                "properties",
                Map.of(
                        "value", Map.of("type", List.of("string", "null")),
                        "confidence", Map.of("type", "number", "minimum", 0, "maximum", 1)));
    }

    private static Map<String, Object> voltageFieldSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(
                "value",
                Map.of(
                        "type",
                        List.of("string", "null"),
                        "enum",
                        Arrays.asList("V127", "V220", "BIVOLT", "BATTERY_DC", null)));
        properties.put("confidence", Map.of("type", "number", "minimum", 0, "maximum", 1));
        return Map.of(
                "type",
                "object",
                "additionalProperties",
                false,
                "required",
                List.of("value", "confidence"),
                "properties",
                properties);
    }

    private static Map<String, Object> qualityIssueSchema() {
        return Map.of(
                "type",
                List.of("string", "null"),
                "enum",
                Arrays.asList("BLURRY", "GLARE", "TOO_DARK", "CUT_OFF", null));
    }

    private LabelExtractionResult parseResponse(String responseBody, long startedNanos) {
        if (responseBody == null || responseBody.isBlank()) {
            throw invalidResponse();
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(responseBody);
        } catch (JsonProcessingException e) {
            throw invalidResponse();
        }
        if (root == null || !root.isObject()) {
            throw invalidResponse();
        }
        JsonNode choices = root.get("choices");
        if (choices == null || !choices.isArray() || choices.isEmpty()) {
            throw invalidResponse();
        }
        JsonNode message = choices.get(0).get("message");
        if (message == null || !message.isObject()) {
            throw invalidResponse();
        }
        JsonNode contentJson = extractContentJson(message.get("content"));
        if (contentJson == null || !contentJson.isObject()) {
            throw invalidResponse();
        }
        ExtractedField brand = parseField(contentJson, "brand");
        ExtractedField model = parseField(contentJson, "model");
        ExtractedField labelType = parseField(contentJson, "labelType");
        ExtractedField serialNumber = sanitizeSerialNumber(parseField(contentJson, "serialNumber"));
        ExtractedField voltage = normalizeVoltage(parseField(contentJson, "voltage"));
        LabelQualityIssue qualityIssue = parseQualityIssue(contentJson);
        LabelExtractionTelemetry telemetry = parseTelemetry(root, startedNanos);
        return new LabelExtractionResult(
                brand, model, labelType, serialNumber, voltage, qualityIssue, telemetry);
    }

    private static JsonNode extractContentJson(JsonNode content) {
        if (content == null || content.isNull()) {
            throw invalidResponse();
        }
        if (content.isObject()) {
            return content;
        }
        if (!content.isTextual()) {
            throw invalidResponse();
        }
        String text = content.asText().trim();
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            if (firstLineEnd < 0) {
                text = text.substring(3).trim();
            } else {
                text = text.substring(firstLineEnd + 1).trim();
            }
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3).trim();
            }
        }
        try {
            return MAPPER.readTree(text);
        } catch (JsonProcessingException e) {
            int firstBrace = text.indexOf('{');
            int lastBrace = text.lastIndexOf('}');
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                try {
                    return MAPPER.readTree(text.substring(firstBrace, lastBrace + 1));
                } catch (JsonProcessingException ignored) {
                    // falls through to invalid response
                }
            }
            throw invalidResponse();
        }
    }

    private static ExtractedField parseField(JsonNode root, String name) {
        JsonNode field = root.get(name);
        if (field == null || field.isNull()) {
            return ExtractedField.empty();
        }
        if (!field.isObject()) {
            throw invalidResponse();
        }
        JsonNode valueNode = field.get("value");
        String value;
        if (valueNode == null || valueNode.isNull()) {
            value = null;
        } else if (valueNode.isTextual()) {
            value = valueNode.textValue();
        } else {
            throw invalidResponse();
        }
        JsonNode confidenceNode = field.get("confidence");
        if (confidenceNode == null || !confidenceNode.isNumber()) {
            throw invalidResponse();
        }
        double confidence = confidenceNode.asDouble();
        if (!Double.isFinite(confidence) || confidence < 0 || confidence > 1) {
            throw invalidResponse();
        }
        try {
            return new ExtractedField(value, confidence);
        } catch (IllegalArgumentException e) {
            throw invalidResponse();
        }
    }

    private static ExtractedField sanitizeSerialNumber(ExtractedField serial) {
        if (serial.value() == null) {
            return ExtractedField.empty();
        }
        String value = serial.value();
        int firstCodePoint = -1;
        int alphanumericCount = 0;
        boolean allSame = true;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            if (!Character.isLetterOrDigit(codePoint)) {
                continue;
            }
            alphanumericCount++;
            if (firstCodePoint < 0) {
                firstCodePoint = codePoint;
            } else if (codePoint != firstCodePoint) {
                allSame = false;
            }
        }
        if (alphanumericCount == 0 || allSame) {
            return ExtractedField.empty();
        }
        return serial;
    }

    private static ExtractedField normalizeVoltage(ExtractedField raw) {
        if (raw.value() == null) {
            return raw;
        }
        String normalized = raw.value().trim().toUpperCase(Locale.ROOT);
        if (VALID_VOLTAGES.contains(normalized)) {
            return ExtractedField.of(normalized, raw.confidence());
        }
        return ExtractedField.empty();
    }

    private static LabelQualityIssue parseQualityIssue(JsonNode root) {
        JsonNode node = root.get("qualityIssue");
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalidResponse();
        }
        String value = node.asText().trim().toUpperCase(Locale.ROOT);
        try {
            return LabelQualityIssue.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw invalidResponse();
        }
    }

    private LabelExtractionTelemetry parseTelemetry(JsonNode root, long startedNanos) {
        String responseModel =
                root.get("model") != null && root.get("model").isTextual()
                        ? root.get("model").asText()
                        : null;
        String llmModel =
                responseModel != null && !responseModel.isBlank()
                        ? responseModel
                        : properties.model();
        JsonNode usage = root.get("usage");
        JsonNode usageNode = usage != null && usage.isObject() ? usage : null;
        Integer tokensIn = intValue(usageNode, "prompt_tokens", "input_tokens");
        Integer tokensOut = intValue(usageNode, "completion_tokens", "output_tokens");
        Long costMicros = costMicros(root, usageNode);
        long latencyMs = Math.max(0, (nanoTime.getAsLong() - startedNanos) / 1_000_000);
        return new LabelExtractionTelemetry(llmModel, latencyMs, tokensIn, tokensOut, costMicros);
    }

    private static Integer intValue(JsonNode usage, String... names) {
        if (usage == null) {
            return null;
        }
        for (String name : names) {
            JsonNode node = usage.get(name);
            if (node != null && node.isNumber() && node.canConvertToInt()) {
                return node.asInt();
            }
        }
        return null;
    }

    private static Long costMicros(JsonNode root, JsonNode usage) {
        Long explicitMicros = longValue(usage, "cost_micros");
        if (explicitMicros == null) {
            explicitMicros = longValue(root, "cost_micros");
        }
        if (explicitMicros != null) {
            return explicitMicros;
        }
        BigDecimal cost = decimalValue(usage, "cost");
        if (cost == null) {
            cost = decimalValue(usage, "total_cost");
        }
        if (cost == null) {
            cost = decimalValue(root, "cost");
        }
        if (cost == null) {
            return null;
        }
        return cost.multiply(MICROS_PER_UNIT).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static Long longValue(JsonNode node, String name) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(name);
        if (value != null && value.isNumber() && value.canConvertToLong()) {
            return value.asLong();
        }
        return null;
    }

    private static BigDecimal decimalValue(JsonNode node, String name) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(name);
        if (value != null && value.isNumber()) {
            return value.decimalValue();
        }
        return null;
    }

    private static boolean isTransientStatus(int status) {
        return status == 429 || status >= 500;
    }

    private Duration backoffBeforeNextAttempt(int attempt) {
        long multiplier = 1L << Math.min(attempt - 1, 10);
        return properties.initialBackoff().multipliedBy(multiplier);
    }

    private static RestClient productionClient(
            LabelScanProperties.Extractor properties,
            RestClient.Builder restClientBuilder,
            Duration remaining) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory();
        requestFactory.setReadTimeout(remaining);
        return restClientBuilder
                .clone()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    private static LabelExtractionUnavailableException invalidResponse() {
        return new LabelExtractionUnavailableException(
                "Label extraction returned an invalid response");
    }

    private static LabelExtractionUnavailableException unavailable() {
        return new LabelExtractionUnavailableException("Label extraction is unavailable");
    }

    @FunctionalInterface
    interface RestClientFactory {
        RestClient create(Duration remaining);
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }
}

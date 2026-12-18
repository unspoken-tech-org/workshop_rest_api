package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** Guards the Docker secret and workflow checks for the label extractor API key. */
class LabelScanSecretsConfigTest {

    @Test
    void shouldMountApiKeyAsSecretAndNeverInEnvironment_whenInQaAndProduction() throws IOException {
        assertSecretMounted(Path.of("compose", "qa.yml"), "workshop_spring_app_qa");
        assertSecretMounted(Path.of("compose", "production.yml"), "workshop_spring_app");
    }

    @Test
    void shouldCheckMissingSecretAndPassItToDeploy_whenInQaAndProdWorkflows() throws IOException {
        String qa =
                Files.readString(Path.of("..", "..", ".github", "workflows", "deploy-api-qa.yml"));
        String prod =
                Files.readString(
                        Path.of("..", "..", ".github", "workflows", "deploy-api-prod.yml"));

        assertThat(qa)
                .contains("Check label scan extractor configuration")
                .contains("vars.LABEL_SCAN_EXTRACTOR_BASE_URL")
                .contains("LABEL_SCAN_EXTRACTOR_MODEL must be a non-empty")
                .contains("secrets.QA_LABEL_SCAN_EXTRACTOR_API_KEY")
                .contains(
                        "label-scan-extractor-api-key: ${{ secrets.QA_LABEL_SCAN_EXTRACTOR_API_KEY }}");
        assertThat(prod)
                .contains("Check label scan extractor configuration")
                .contains("vars.LABEL_SCAN_EXTRACTOR_BASE_URL")
                .contains("LABEL_SCAN_EXTRACTOR_MODEL must be a non-empty")
                .contains("secrets.PROD_LABEL_SCAN_EXTRACTOR_API_KEY")
                .contains(
                        "label-scan-extractor-api-key: ${{ secrets.PROD_LABEL_SCAN_EXTRACTOR_API_KEY }}");
    }

    @Test
    void shouldWriteSecretFileToServer_whenDeployScriptsRun() throws IOException {
        for (String script :
                List.of(
                        "../../.github/scripts/api-qa/deploy.sh",
                        "../../.github/scripts/api/deploy.sh")) {
            assertThat(Files.readString(Path.of(script)))
                    .contains("config/secrets/label_scan_extractor_api_key")
                    .doesNotContain("APP_LABEL_SCAN_EXTRACTOR_API_KEY=");
        }
        for (String action :
                List.of(
                        "../../.github/actions/api-qa/deploy-via-ssh-api-qa/action.yml",
                        "../../.github/actions/api/deploy-via-ssh-api/action.yml")) {
            assertThat(Files.readString(Path.of(action)))
                    .contains("/tmp/label_scan_extractor_api_key")
                    .contains("config/secrets/label_scan_extractor_api_key");
        }
    }

    private static void assertSecretMounted(Path composePath, String serviceName)
            throws IOException {
        Map<Object, Object> root = loadMap(composePath);
        Map<Object, Object> service = asMap(asMap(root.get("services")).get(serviceName));
        Map<Object, Object> environment = asMap(service.get("environment"));

        assertThat(environment)
                .as("%s environment", composePath)
                .doesNotContainKey("APP_LABEL_SCAN_EXTRACTOR_API_KEY")
                .containsKeys(
                        "APP_LABEL_SCAN_EXTRACTOR_BASE_URL",
                        "APP_LABEL_SCAN_EXTRACTOR_MODEL",
                        "APP_LABEL_SCAN_EXTRACTOR_TIMEOUT",
                        "APP_LABEL_SCAN_EXTRACTOR_REASONING_EFFORT",
                        "APP_LABEL_SCAN_EXTRACTOR_ZDR",
                        "APP_LABEL_SCAN_EXTRACTOR_TRAINING",
                        "APP_LABEL_SCAN_EXTRACTOR_USER_AGENT",
                        "APP_LABEL_SCAN_EXTRACTOR_SESSION_HEADER_NAME",
                        "APP_LABEL_SCAN_EXTRACTOR_SESSION_HEADER_VALUE",
                        "APP_LABEL_SCAN_DAILY_LIMIT",
                        "APP_LABEL_SCAN_SAMPLE_COLLECTION_ENABLED");

        List<Map<Object, Object>> secretEntries = new ArrayList<>();
        for (Object entry : (List<?>) service.get("secrets")) {
            secretEntries.add(asMap(entry));
        }
        assertThat(secretEntries)
                .anySatisfy(secret -> {
                    assertThat(secret.get("source")).isEqualTo("label_scan_extractor_api_key");
                    assertThat(secret.get("target")).isEqualTo("APP_LABEL_SCAN_EXTRACTOR_API_KEY");
                });

        Map<Object, Object> topSecrets = asMap(root.get("secrets"));
        assertThat(asMap(topSecrets.get("label_scan_extractor_api_key")).get("file"))
                .isEqualTo("./config/secrets/label_scan_extractor_api_key");
    }

    private static Map<Object, Object> loadMap(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path)) {
            return asMap(new Yaml().load(reader));
        }
    }

    private static Map<Object, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        Map<?, ?> raw = (Map<?, ?>) value;
        Map<Object, Object> result = new LinkedHashMap<>(raw.size());
        result.putAll(raw);
        return result;
    }
}

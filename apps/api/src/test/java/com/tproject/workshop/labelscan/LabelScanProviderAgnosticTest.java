package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The label scan code, properties and deploy configuration never name an LLM provider. */
class LabelScanProviderAgnosticTest {

    private static final List<String> PROVIDER_NAMES =
            List.of(
                    "openai",
                    "opencode",
                    "anthropic",
                    "claude",
                    "deepseek",
                    "gemini",
                    "hy4",
                    "gpt-");

    @Test
    void shouldNotLeakProviderName_whenInLabelScanCodePropertiesOrDeployConfig()
            throws IOException {
        List<Path> files = new ArrayList<>();
        addTree(Path.of("src", "main", "java", "com", "tproject", "workshop", "labelscan"), files);
        files.addAll(
                List.of(
                        Path.of("src", "main", "resources", "application.yml"),
                        Path.of("src", "main", "resources", "application-local.yml"),
                        Path.of("src", "main", "resources", "application-qa.yml"),
                        Path.of("src", "main", "resources", "application-production.yml"),
                        Path.of("compose", "qa.yml"),
                        Path.of("compose", "production.yml"),
                        Path.of("..", "..", ".github", "workflows", "deploy-api-qa.yml"),
                        Path.of("..", "..", ".github", "workflows", "deploy-api-prod.yml"),
                        Path.of(
                                "..",
                                "..",
                                ".github",
                                "actions",
                                "api-qa",
                                "deploy-via-ssh-api-qa",
                                "action.yml"),
                        Path.of(
                                "..",
                                "..",
                                ".github",
                                "actions",
                                "api",
                                "deploy-via-ssh-api",
                                "action.yml"),
                        Path.of("..", "..", ".github", "scripts", "api-qa", "deploy.sh"),
                        Path.of("..", "..", ".github", "scripts", "api", "deploy.sh")));

        for (Path file : files) {
            String content = Files.readString(file).toLowerCase(Locale.ROOT);
            for (String provider : PROVIDER_NAMES) {
                assertThat(content)
                        .as("%s must not contain provider name '%s'", file, provider)
                        .doesNotContain(provider);
            }
        }
        assertThat(files).isNotEmpty();
    }

    private static void addTree(Path root, List<Path> files) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(Files::isRegularFile).forEach(files::add);
        }
    }
}

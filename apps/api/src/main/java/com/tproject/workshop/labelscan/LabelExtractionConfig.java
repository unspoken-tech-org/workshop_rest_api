package com.tproject.workshop.labelscan;

import com.tproject.workshop.labelscan.extractor.ChatCompletionsLabelExtractor;
import com.tproject.workshop.labelscan.extractor.FakeLabelExtractor;
import com.tproject.workshop.labelscan.extractor.LabelExtractor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Chooses the {@link LabelExtractor}: the HTTP chat-completions adapter when {@code
 * app.label-scan.extractor.mode=http}, or the deterministic fixture extractor when {@code
 * mode=fake} (test/E2E only). An incomplete HTTP configuration fails the startup.
 */
@Slf4j
@Configuration
public class LabelExtractionConfig {

    @Bean
    LabelExtractor labelExtractor(
            LabelScanProperties properties, RestClient.Builder restClientBuilder) {
        properties.validate();
        if (LabelScanProperties.MODE_FAKE.equals(properties.normalizedMode())) {
            log.info("Label extractor enabled (mode=fake)");
            return new FakeLabelExtractor(properties.fakeFixture());
        }
        LabelScanProperties.Extractor extractorProperties = properties.extractor();
        ChatCompletionsLabelExtractor extractor =
                new ChatCompletionsLabelExtractor(extractorProperties, restClientBuilder);
        log.info(
                "Label extractor enabled (mode=http, model={}, timeout={})",
                extractorProperties.model(),
                extractorProperties.timeout());
        return extractor;
    }
}

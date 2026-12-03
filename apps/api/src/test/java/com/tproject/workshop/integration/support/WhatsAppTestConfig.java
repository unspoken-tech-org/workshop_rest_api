package com.tproject.workshop.integration.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the real WhatsApp provider in the single integration-test context. */
@TestConfiguration(proxyBeanMethods = false)
public class WhatsAppTestConfig {

    @Bean
    @Primary
    RecordingWhatsAppNotificationProvider recordingWhatsAppNotificationProvider() {
        return new RecordingWhatsAppNotificationProvider();
    }
}

package com.tproject.workshop.notification.whatsapp;

import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Chooses the WhatsApp provider from {@code workshop.notifications.whatsapp.provider}. */
@Slf4j
@Configuration
public class WhatsAppNotificationConfig {

    @Bean
    WhatsAppNotificationProvider whatsAppNotificationProvider(
            WhatsAppNotificationProperties properties, RestClient.Builder restClientBuilder) {
        if (!properties.usesWaha()) {
            log.info(
                    "Automatic WhatsApp notifications disabled (enabled={}, provider={})",
                    properties.enabled(),
                    properties.provider());
            return new NoopWhatsAppNotificationProvider();
        }
        log.info(
                "Automatic WhatsApp notifications enabled through WAHA session {}",
                properties.waha().session());
        WhatsAppNotificationProvider provider =
                new WahaWhatsAppNotificationProvider(
                        wahaRestClient(properties, restClientBuilder), properties.waha().session());
        return properties.hasDevGuard()
                ? new DevGuardWhatsAppNotificationProvider(
                        provider, properties.devRedirectTo(), properties.devAllowlist())
                : provider;
    }

    @Bean
    WhatsAppSessionGateway whatsAppSessionGateway(
            WhatsAppNotificationProperties properties, RestClient.Builder restClientBuilder) {
        if (!properties.usesWaha()) {
            return new NoopWhatsAppSessionGateway();
        }
        return new WahaSessionClient(
                wahaRestClient(properties, restClientBuilder), properties.waha().session());
    }

    private static RestClient wahaRestClient(
            WhatsAppNotificationProperties properties, RestClient.Builder restClientBuilder) {
        WhatsAppNotificationProperties.Waha waha = properties.waha();
        if (waha.baseUrl() == null || waha.baseUrl().isBlank()) {
            throw new IllegalStateException(
                    "workshop.notifications.whatsapp.waha.base-url is required for provider waha");
        }
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(waha.connectTimeout());
        requestFactory.setReadTimeout(waha.readTimeout());
        RestClient.Builder builder =
                restClientBuilder.clone().baseUrl(waha.baseUrl()).requestFactory(requestFactory);
        Optional.ofNullable(waha.apiKey())
                .filter(key -> !key.isBlank())
                .ifPresent(key -> builder.defaultHeader("X-Api-Key", key));
        return builder.build();
    }
}

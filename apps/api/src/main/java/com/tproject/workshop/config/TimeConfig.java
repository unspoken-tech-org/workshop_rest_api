package com.tproject.workshop.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TimeConfig {

    /** Workshop zone id, usable in annotations such as {@code @Scheduled(zone = ...)}. */
    public static final String WORKSHOP_ZONE_ID = "America/Sao_Paulo";

    public static final ZoneId WORKSHOP_ZONE = ZoneId.of(WORKSHOP_ZONE_ID);

    @Bean
    public Clock clock() {
        return Clock.system(WORKSHOP_ZONE);
    }
}

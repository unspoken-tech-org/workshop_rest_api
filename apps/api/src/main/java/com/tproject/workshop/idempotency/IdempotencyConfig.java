package com.tproject.workshop.idempotency;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class IdempotencyConfig {

    /**
     * Paths (POST) that honour {@code Idempotency-Key}. Add new endpoints here. Servlet patterns:
     * an exact path, or a {@code /*} prefix that matches every sub-path ({@code
     * /v1/service-orders/*} covers {@code /v1/service-orders/{id}/photos}). The key is scoped by
     * principal and request URI, so sub-paths never share stored responses.
     */
    static final String[] IDEMPOTENT_PATHS = {
        "/v1/payment", "/v1/service-orders", "/v1/service-orders/*"
    };

    /** After the Spring Security chain (order -100), so the principal is already set. */
    private static final int ORDER_AFTER_SECURITY = -50;

    @Bean
    public FilterRegistrationBean<IdempotencyFilter> idempotencyFilterRegistration(
            IdempotencyService service, ObjectMapper objectMapper) {
        var registration =
                new FilterRegistrationBean<>(new IdempotencyFilter(service, objectMapper));
        registration.addUrlPatterns(IDEMPOTENT_PATHS);
        registration.setOrder(ORDER_AFTER_SECURITY);
        return registration;
    }
}

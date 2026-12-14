package com.vycepay.common.kyc;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vycepay.common.kyc.port.DiditPort;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;

/**
 * Wires {@link DiditPort} with timeouts and Resilience4j.
 * Imported via AutoConfiguration.imports; used by KycDiditFacade.
 */
@Configuration
@EnableConfigurationProperties(DiditProperties.class)
@ConditionalOnProperty(prefix = "vycepay.kyc.didit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DiditClientConfig {

    private static final String RESILIENCE_INSTANCE = "diditKyc";

    @Bean
    public DiditPort diditPort(
            DiditProperties props,
            RestTemplateBuilder restTemplateBuilder,
            ObjectMapper objectMapper,
            @Autowired(required = false) CircuitBreakerRegistry circuitBreakerRegistry,
            @Autowired(required = false) RetryRegistry retryRegistry) {
        RestTemplate api = build(restTemplateBuilder, props.getConnectTimeoutMs(), props.getReadTimeoutMs());
        RestTemplate media = build(restTemplateBuilder, props.getConnectTimeoutMs(), props.getMediaReadTimeoutMs());
        CircuitBreaker cb = circuitBreakerRegistry != null
                ? circuitBreakerRegistry.circuitBreaker(RESILIENCE_INSTANCE) : null;
        Retry retry = retryRegistry != null ? retryRegistry.retry(RESILIENCE_INSTANCE) : null;
        return new DiditApiAdapter(props, api, media, objectMapper, cb, retry);
    }

    private static RestTemplate build(RestTemplateBuilder builder, int connectMs, int readMs) {
        return builder
                .setConnectTimeout(Duration.ofMillis(connectMs))
                .setReadTimeout(Duration.ofMillis(readMs))
                .build();
    }
}

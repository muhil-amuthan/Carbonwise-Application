package com.carbonwise.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@Configuration
public class AiRestTemplateConfig {

    @Bean(name = "aiRestTemplate")
    public RestTemplate aiRestTemplate(
            @Value("${ai.connect-timeout-ms:5000}") int connectTimeoutMs,
            @Value("${ai.read-timeout-ms:15000}") int readTimeoutMs) {
        if (connectTimeoutMs <= 0 || readTimeoutMs <= 0) {
            throw new IllegalArgumentException(
                    "AI RestTemplate timeouts must be positive integers.");
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return new RestTemplate(factory);
    }
}

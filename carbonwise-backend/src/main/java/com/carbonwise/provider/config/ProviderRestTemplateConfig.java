package com.carbonwise.provider.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@Configuration
public class ProviderRestTemplateConfig {

    @Bean(name = "providerRestTemplate")
    public RestTemplate providerRestTemplate(ProviderProperties properties) {
        int connectMs = Math.max(1000, properties.getConnectTimeoutMs());
        int readMs = Math.max(1000, properties.getReadTimeoutMs());
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectMs);
        factory.setReadTimeout(readMs);
        return new RestTemplate(factory);
    }
}

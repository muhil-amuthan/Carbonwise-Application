package com.carbonwise.provider.adapter;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.ProviderRegistryService;
import com.carbonwise.provider.spi.WeatherProvider;
import com.carbonwise.provider.util.ProviderFetchException;
import com.carbonwise.provider.util.ProviderRetryExecutor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class OpenWeatherMapAdapter implements WeatherProvider {

    private final RestTemplate restTemplate;
    private final ProviderProperties properties;
    private final ProviderRegistryService registry;
    private final ProviderRetryExecutor retryExecutor;
    private final ObjectMapper objectMapper;

    public OpenWeatherMapAdapter(
            @Qualifier("providerRestTemplate") RestTemplate restTemplate,
            ProviderProperties properties,
            ProviderRegistryService registry,
            ProviderRetryExecutor retryExecutor,
            ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.properties = properties;
        this.registry = registry;
        this.retryExecutor = retryExecutor;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    @Override
    public String providerKey() {
        return ProviderRegistryService.KEY_OPENWEATHERMAP;
    }

    @Override
    public String displayName() {
        return "OpenWeatherMap 2.5";
    }

    @Override
    public boolean isConfigured() {
        return registry.resolveCredential(providerKey()).isPresent();
    }

    @Override
    public ProviderDTO.WeatherObservationDTO fetchCurrent(Double latitude, Double longitude, String region) {
        String apiKey = requireApiKey();
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getOpenweathermap().getBaseUrl());
        String url = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/data/2.5/weather")
                .queryParam("lat", latitude)
                .queryParam("lon", longitude)
                .queryParam("units", "metric")
                .queryParam("appid", apiKey)
                .toUriString();

        JsonNode root = fetchJson(url);
        return parseNode(root, latitude, longitude, region, "CURRENT", "MEASURED", true);
    }

    @Override
    public ProviderDTO.WeatherForecastResponse fetchForecast(
            Double latitude, Double longitude, String region, int hours) {
        String apiKey = requireApiKey();
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getOpenweathermap().getBaseUrl());
        int count = Math.min(40, Math.max(1, (int) Math.ceil(hours / 3.0)));
        String url = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/data/2.5/forecast")
                .queryParam("lat", latitude)
                .queryParam("lon", longitude)
                .queryParam("units", "metric")
                .queryParam("cnt", count)
                .queryParam("appid", apiKey)
                .toUriString();

        JsonNode root = fetchJson(url);
        JsonNode list = root.path("list");
        List<ProviderDTO.WeatherObservationDTO> points = new ArrayList<>();
        if (list.isArray()) {
            for (JsonNode item : list) {
                points.add(parseNode(item, latitude, longitude, region, "FORECAST", "FORECAST", false));
            }
        }
        return ProviderDTO.WeatherForecastResponse.builder()
                .region(region)
                .latitude(latitude)
                .longitude(longitude)
                .provider(providerKey())
                .isLive(!points.isEmpty())
                .stale(false)
                .status(points.isEmpty() ? "unavailable" : "ok")
                .limitation("OpenWeatherMap 2.5 free-tier forecast is reported in 3-hour intervals.")
                .points(points)
                .build();
    }

    private ProviderDTO.WeatherObservationDTO parseNode(
            JsonNode node,
            Double latitude,
            Double longitude,
            String region,
            String observationType,
            String classification,
            boolean isLive) {
        JsonNode main = node.path("main");
        JsonNode wind = node.path("wind");
        JsonNode clouds = node.path("clouds");
        JsonNode weatherArr = node.path("weather");
        String condition = null;
        String description = null;
        if (weatherArr.isArray() && !weatherArr.isEmpty()) {
            condition = weatherArr.get(0).path("main").asText(null);
            description = weatherArr.get(0).path("description").asText(null);
        }
        long dtEpoch = node.path("dt").asLong(0L);
        String observedAt = dtEpoch > 0 ? Instant.ofEpochSecond(dtEpoch).toString() : Instant.now().toString();

        return ProviderDTO.WeatherObservationDTO.builder()
                .region(region)
                .latitude(latitude)
                .longitude(longitude)
                .observationType(observationType)
                .temperatureC(readNullableDouble(main, "temp"))
                .humidityPercent(readNullableDouble(main, "humidity"))
                .windSpeedMs(readNullableDouble(wind, "speed"))
                .cloudCoveragePercent(readNullableDouble(clouds, "all"))
                .weatherCondition(condition)
                .weatherDescription(description)
                .observedAt(observedAt)
                .fetchedAt(Instant.now().toString())
                .provider(providerKey())
                .classification(classification)
                .isLive(isLive)
                .stale(false)
                .status("ok")
                .build();
    }

    private JsonNode fetchJson(String url) {
        long start = System.currentTimeMillis();
        try {
            JsonNode result = retryExecutor.execute(
                    providerKey(),
                    properties.getMaxRetries(),
                    properties.getRetryBackoffMs(),
                    () -> {
                        ResponseEntity<String> resp = restTemplate.getForEntity(url, String.class);
                        if (resp.getBody() == null || resp.getBody().isBlank()) {
                            throw ProviderFetchException.error(502, "OpenWeatherMap returned an empty response.", true, null);
                        }
                        try {
                            return objectMapper.readTree(resp.getBody());
                        } catch (Exception ex) {
                            throw ProviderFetchException.error(502, "OpenWeatherMap returned malformed JSON.", false, ex);
                        }
                    });
            registry.recordSuccess(providerKey(), System.currentTimeMillis() - start);
            return result;
        } catch (ProviderFetchException ex) {
            registry.recordFailure(providerKey(), ex, System.currentTimeMillis() - start);
            throw ex;
        }
    }

    private String requireApiKey() {
        ProviderRegistryService.ResolvedCredential cred = registry.resolveCredential(providerKey());
        if (cred.apiKey() == null || cred.apiKey().isBlank()) {
            throw ProviderFetchException.unconfigured("OPENWEATHERMAP_API_KEY is not configured.");
        }
        return cred.apiKey().trim();
    }

    private static Double readNullableDouble(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field) || !node.get(field).isNumber()) return null;
        double v = node.get(field).asDouble();
        return Double.isFinite(v) ? Math.round(v * 100.0) / 100.0 : null;
    }
}

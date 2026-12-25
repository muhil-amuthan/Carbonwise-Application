package com.carbonwise.ai;

import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class AiServiceClient {

    private static final Set<Integer> VALID_WINDOWS = Set.of(1, 6, 12, 24);

    private final String aiServerUrl;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public AiServiceClient(
            @Value("${ai.server-url}") String aiServerUrl,
            @Value("${ai.connect-timeout-ms:5000}") int connectTimeoutMs,
            @Value("${ai.read-timeout-ms:15000}") int readTimeoutMs) {
        this.aiServerUrl = normalizeBaseUrl(aiServerUrl);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(connectTimeoutMs, 500));
        factory.setReadTimeout(Math.max(readTimeoutMs, 1000));
        this.restTemplate = new RestTemplate(factory);
    }

    /** Package-private/testing constructor allowing injection of a configured RestTemplate. */
    public AiServiceClient(String aiServerUrl, RestTemplate restTemplate) {
        this.aiServerUrl = normalizeBaseUrl(aiServerUrl);
        this.restTemplate = restTemplate;
    }

    private static String normalizeBaseUrl(String url) {
        String trimmed = (url == null ? "" : url.trim());
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public PredictionDTO getPrediction(int hours) {
        if (!VALID_WINDOWS.contains(hours)) {
            throw new IllegalArgumentException("Invalid prediction window. Allowed values: 1, 6, 12, 24.");
        }
        String url = aiServerUrl + "/api/prediction/" + hours + "h";
        try {
            PredictionDTO dto = restTemplate.getForObject(url, PredictionDTO.class);
            if (dto == null) {
                throw new AiServiceUnavailableException("AI service returned an empty prediction response.");
            }
            return dto;
        } catch (HttpStatusCodeException ex) {
            log.warn("AI service returned HTTP {} for prediction {}h", ex.getStatusCode().value(), hours);
            throw new AiServiceUnavailableException(
                "Carbon prediction service is currently unavailable (upstream HTTP " + ex.getStatusCode().value() + ").",
                ex
            );
        } catch (ResourceAccessException ex) {
            log.warn("AI service connection/timeout failure for prediction {}h: {}", hours, ex.getMessage());
            throw new AiServiceUnavailableException(
                "Carbon prediction service timed out or could not be reached.",
                ex
            );
        } catch (RestClientException ex) {
            log.warn("AI service error for prediction {}h: {}", hours, ex.getMessage());
            throw new AiServiceUnavailableException(
                "Carbon prediction service encountered an error.",
                ex
            );
        }
    }

    public Map<String, Object> getLiveStatus() {
        String url = aiServerUrl + "/api/prediction/live";
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            return response.getBody() != null ? response.getBody() : Map.of("status", "unavailable", "isLive", false);
        } catch (HttpStatusCodeException ex) {
            // Flask intentionally returns HTTP 503 with honest JSON when no live feed is configured.
            try {
                String rawBody = ex.getResponseBodyAsString();
                if (rawBody != null && !rawBody.isBlank()) {
                    Map<String, Object> parsed = objectMapper.readValue(
                        rawBody,
                        new TypeReference<Map<String, Object>>() {}
                    );
                    if (parsed != null && !parsed.isEmpty()) {
                        return parsed;
                    }
                }
            } catch (Exception parseEx) {
                log.debug("Could not parse upstream live status payload: {}", parseEx.getMessage());
            }
            Map<String, Object> unavailable = new HashMap<>();
            unavailable.put("status", "unavailable");
            unavailable.put("isLive", false);
            unavailable.put("message", "No real-time grid carbon intensity feed is configured.");
            return unavailable;
        } catch (RestClientException ex) {
            log.warn("AI service live status unreachable: {}", ex.getMessage());
            throw new AiServiceUnavailableException("AI service live status is currently unavailable.", ex);
        }
    }

    public Map<String, Object> getRecommendation(String device, int hours) {
        if (!VALID_WINDOWS.contains(hours)) {
            throw new IllegalArgumentException("Invalid planning window. Allowed values: 1, 6, 12, 24.");
        }
        String safeDevice = (device == null || device.isBlank()) ? "general" : device.trim();
        String url = UriComponentsBuilder.fromHttpUrl(aiServerUrl + "/api/recommendation")
            .queryParam("device", safeDevice)
            .queryParam("hours", hours)
            .toUriString();
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            if (response.getBody() == null) {
                throw new AiServiceUnavailableException("AI recommendation service returned an empty response.");
            }
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            log.warn("AI service returned HTTP {} for recommendation ({}, {}h)", ex.getStatusCode().value(), safeDevice, hours);
            throw new AiServiceUnavailableException(
                "AI recommendation service is currently unavailable (upstream HTTP " + ex.getStatusCode().value() + ").",
                ex
            );
        } catch (ResourceAccessException ex) {
            log.warn("AI recommendation service timeout/connection failure: {}", ex.getMessage());
            throw new AiServiceUnavailableException("AI recommendation service timed out or could not be reached.", ex);
        } catch (RestClientException ex) {
            log.warn("AI recommendation service error: {}", ex.getMessage());
            throw new AiServiceUnavailableException("AI recommendation service encountered an error.", ex);
        }
    }

    public Map<String, Object> getSpatialInterpolation(
            List<Map<String, Object>> sensorData,
            int gridResolution) {
        if (gridResolution < 1 || gridResolution > 50) {
            throw new IllegalArgumentException("'grid_resolution' must be between 1 and 50.");
        }
        if (sensorData == null || sensorData.isEmpty()) {
            Map<String, Object> unavailable = new HashMap<>();
            unavailable.put("status", "unavailable");
            unavailable.put("error", "No sensor readings available for spatial interpolation.");
            unavailable.put("gridResolution", gridResolution);
            unavailable.put("totalCells", 0);
            unavailable.put("hotspots", 0);
            unavailable.put("greenZones", 0);
            unavailable.put("grid", List.of());
            return unavailable;
        }

        String url = aiServerUrl + "/api/gis/interpolate";
        Map<String, Object> payload = new HashMap<>();
        payload.put("sensor_data", sensorData);
        payload.put("grid_resolution", gridResolution);

        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                url,
                HttpMethod.POST,
                new HttpEntity<>(payload),
                new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            if (response.getBody() == null) {
                throw new AiServiceUnavailableException("AI spatial interpolation returned an empty response.");
            }
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            log.warn("AI GIS interpolation returned HTTP {}", ex.getStatusCode().value());
            if (ex.getStatusCode().value() == 400) {
                throw new IllegalArgumentException("Invalid sensor data for spatial interpolation.");
            }
            throw new AiServiceUnavailableException(
                "Spatial interpolation service is currently unavailable (upstream HTTP " + ex.getStatusCode().value() + ").",
                ex
            );
        } catch (ResourceAccessException ex) {
            log.warn("AI GIS interpolation timeout/connection failure: {}", ex.getMessage());
            throw new AiServiceUnavailableException("Spatial interpolation service timed out or could not be reached.", ex);
        } catch (RestClientException ex) {
            log.warn("AI GIS interpolation error: {}", ex.getMessage());
            throw new AiServiceUnavailableException("Spatial interpolation service encountered an error.", ex);
        }
    }

    /** Backwards-compatible overload; returns honest unavailable payload when no sensor points are supplied. */
    public Map<String, Object> getSpatialInterpolation(int gridResolution) {
        return getSpatialInterpolation(List.of(), gridResolution);
    }

    public boolean isHealthy() {
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                aiServerUrl + "/health",
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception ex) {
            log.debug("AI health check failed: {}", ex.getMessage());
            return false;
        }
    }
}

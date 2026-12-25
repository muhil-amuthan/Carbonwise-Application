package com.carbonwise.ai;

import com.carbonwise.dto.DeviceRecommendationDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class AiServiceClient {

    public static final Set<Integer> ALLOWED_HORIZONS = Set.of(1, 6, 12, 24);
    private static final int MIN_GRID_RESOLUTION = 1;
    private static final int MAX_GRID_RESOLUTION = 50;

    private final RestTemplate restTemplate;
    private final String aiServerUrl;
    private final ObjectMapper objectMapper;

    @Autowired
    public AiServiceClient(
            @Qualifier("aiRestTemplate") RestTemplate restTemplate,
            @Value("${ai.server-url}") String aiServerUrl,
            ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.aiServerUrl = normalizeBaseUrl(aiServerUrl);
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    /** Constructor for tests injecting a custom RestTemplate (e.g., MockRestServiceServer). */
    public AiServiceClient(String aiServerUrl, RestTemplate restTemplate) {
        this(restTemplate, aiServerUrl, new ObjectMapper());
    }

    private static String normalizeBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "http://localhost:5000";
        }
        String trimmed = rawUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static void validateHorizon(int hours) {
        if (!ALLOWED_HORIZONS.contains(hours)) {
            throw new IllegalArgumentException(
                    "Invalid prediction window: " + hours + ". Allowed values: 1, 6, 12, 24.");
        }
    }

    public PredictionDTO getPrediction(int hours) {
        validateHorizon(hours);
        String url = aiServerUrl + "/api/prediction/" + hours + "h";
        try {
            PredictionDTO dto = restTemplate.getForObject(url, PredictionDTO.class);
            if (dto == null) {
                throw new AiServiceUnavailableException("AI service returned an empty prediction response.");
            }
            if ("unavailable".equalsIgnoreCase(dto.getStatus())) {
                throw new AiServiceUnavailableException(
                        dto.getError() != null && !dto.getError().isBlank()
                                ? dto.getError()
                                : "Carbon prediction service reported unavailable.");
            }
            if (dto.getStatus() == null || dto.getStatus().isBlank()) {
                dto.setStatus("ok");
            }
            return dto;
        } catch (HttpStatusCodeException ex) {
            String detail = extractErrorMessage(
                    ex.getResponseBodyAsString(),
                    "Carbon prediction service returned HTTP " + ex.getStatusCode().value() + ".");
            if (ex.getStatusCode().value() == 400) {
                throw new IllegalArgumentException(detail, ex);
            }
            log.warn("Flask AI prediction ({}h) returned HTTP {}: {}", hours, ex.getStatusCode().value(), detail);
            throw new AiServiceUnavailableException(detail, ex);
        } catch (ResourceAccessException ex) {
            log.warn("Flask AI prediction ({}h) timed out or unreachable at {}: {}", hours, url, ex.getMessage());
            throw new AiServiceUnavailableException(
                    "Carbon prediction service timed out or could not be reached.", ex);
        } catch (RestClientException ex) {
            log.warn("Flask AI prediction ({}h) client error: {}", hours, ex.getMessage());
            throw new AiServiceUnavailableException(
                    "Carbon prediction service encountered a communication error.", ex);
        }
    }

    /**
     * Calls Flask POST /api/prediction/{hours}h with validated live grid + weather context.
     * Existing GET /api/prediction/{hours}h remains unchanged when live context is incomplete.
     */
    public PredictionDTO getPredictionWithContext(int hours, Map<String, Object> context) {
        validateHorizon(hours);
        if (context == null || context.isEmpty()) {
            return getPrediction(hours);
        }
        String url = aiServerUrl + "/api/prediction/" + hours + "h";
        try {
            ResponseEntity<PredictionDTO> response = restTemplate.exchange(
                    url, HttpMethod.POST, new HttpEntity<>(context), PredictionDTO.class);
            PredictionDTO dto = response.getBody();
            if (dto == null) {
                throw new AiServiceUnavailableException("AI service returned an empty context prediction response.");
            }
            if ("unavailable".equalsIgnoreCase(dto.getStatus())) {
                throw new AiServiceUnavailableException(
                        dto.getError() != null && !dto.getError().isBlank()
                                ? dto.getError()
                                : "Carbon prediction service reported unavailable.");
            }
            if (dto.getStatus() == null || dto.getStatus().isBlank()) {
                dto.setStatus("ok");
            }
            return dto;
        } catch (HttpStatusCodeException ex) {
            String detail = extractErrorMessage(
                    ex.getResponseBodyAsString(),
                    "Carbon prediction service returned HTTP " + ex.getStatusCode().value() + ".");
            if (ex.getStatusCode().value() == 400) {
                throw new IllegalArgumentException(detail, ex);
            }
            log.warn("Flask AI context prediction ({}h) returned HTTP {}: {}", hours, ex.getStatusCode().value(), detail);
            throw new AiServiceUnavailableException(detail, ex);
        } catch (ResourceAccessException ex) {
            log.warn("Flask AI context prediction ({}h) timed out or unreachable at {}: {}", hours, url, ex.getMessage());
            throw new AiServiceUnavailableException(
                    "Carbon prediction service timed out or could not be reached.", ex);
        } catch (RestClientException ex) {
            log.warn("Flask AI context prediction ({}h) client error: {}", hours, ex.getMessage());
            throw new AiServiceUnavailableException(
                    "Carbon prediction service encountered a communication error.", ex);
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
            Map<String, Object> body = response.getBody();
            if (body != null && !body.isEmpty()) {
                return body;
            }
            return unavailableLiveStatus("No real-time grid carbon intensity feed is configured.");
        } catch (HttpStatusCodeException ex) {
            Map<String, Object> parsed = parseMapBody(ex.getResponseBodyAsString());
            if (parsed != null && !parsed.isEmpty()) {
                parsed.putIfAbsent("status", "unavailable");
                parsed.putIfAbsent("isLive", false);
                return parsed;
            }
            log.warn("Flask live status returned HTTP {}", ex.getStatusCode().value());
            return unavailableLiveStatus(extractErrorMessage(
                    ex.getResponseBodyAsString(),
                    "No real-time grid carbon intensity feed is configured."));
        } catch (ResourceAccessException ex) {
            log.warn("Flask live status timed out or unreachable at {}: {}", url, ex.getMessage());
            return unavailableLiveStatus("AI live status service is unreachable or timed out.");
        } catch (RestClientException ex) {
            log.warn("Flask live status client error: {}", ex.getMessage());
            return unavailableLiveStatus("AI live status service is currently unavailable.");
        }
    }

    public DeviceRecommendationDTO getRecommendation(String deviceType, int hours) {
        validateHorizon(hours);
        String resolvedDevice = (deviceType == null || deviceType.isBlank()) ? "general" : deviceType.trim();
        String url = UriComponentsBuilder.fromHttpUrl(aiServerUrl + "/api/recommendation")
                .queryParam("device", resolvedDevice)
                .queryParam("hours", hours)
                .toUriString();

        try {
            ResponseEntity<DeviceRecommendationDTO> response =
                    restTemplate.getForEntity(url, DeviceRecommendationDTO.class);
            DeviceRecommendationDTO body = response.getBody();
            if (body == null) {
                return unavailableRecommendation(resolvedDevice, hours,
                        "AI recommendation service returned an empty response.");
            }
            if (body.getStatus() == null || body.getStatus().isBlank()) {
                body.setStatus("ok");
            }
            return body;
        } catch (HttpStatusCodeException ex) {
            String detail = extractErrorMessage(
                    ex.getResponseBodyAsString(),
                    "AI recommendation service returned HTTP " + ex.getStatusCode().value() + ".");
            if (ex.getStatusCode().value() == 400) {
                throw new IllegalArgumentException(detail, ex);
            }
            DeviceRecommendationDTO parsed = tryParseRecommendationBody(ex.getResponseBodyAsString());
            if (parsed != null) {
                if (parsed.getStatus() == null || parsed.getStatus().isBlank()) {
                    parsed.setStatus("unavailable");
                }
                return parsed;
            }
            log.warn("Flask AI recommendation returned HTTP {}: {}", ex.getStatusCode().value(), detail);
            return unavailableRecommendation(resolvedDevice, hours, detail);
        } catch (ResourceAccessException ex) {
            log.warn("Flask AI recommendation timed out or unreachable at {}: {}", url, ex.getMessage());
            return unavailableRecommendation(resolvedDevice, hours,
                    "AI recommendation service is unreachable or timed out.");
        } catch (RestClientException ex) {
            log.error("Unexpected error calling Flask AI recommendation: {}", ex.getMessage());
            return unavailableRecommendation(resolvedDevice, hours,
                    "Failed to communicate with AI recommendation service.");
        }
    }

    public Map<String, Object> getSpatialInterpolation(int gridResolution) {
        return getSpatialInterpolation(Collections.emptyList(), gridResolution);
    }

    public Map<String, Object> getSpatialInterpolation(
            List<Map<String, Object>> sensorData,
            int gridResolution) {
        if (gridResolution < MIN_GRID_RESOLUTION || gridResolution > MAX_GRID_RESOLUTION) {
            throw new IllegalArgumentException(
                    "'grid_resolution' must be between " + MIN_GRID_RESOLUTION + " and " + MAX_GRID_RESOLUTION + ".");
        }
        if (sensorData == null || sensorData.isEmpty()) {
            return unavailableSpatial(gridResolution, "No sensor readings available for spatial interpolation.");
        }

        List<Map<String, Object>> sanitizedReadings = new ArrayList<>(sensorData.size());
        for (int i = 0; i < sensorData.size(); i++) {
            Map<String, Object> entry = sensorData.get(i);
            if (entry == null) {
                throw new IllegalArgumentException("sensor_data[" + i + "] must not be null.");
            }
            double lat = requireFiniteNumber(entry.get("latitude"), "sensor_data[" + i + "].latitude");
            double lng = requireFiniteNumber(entry.get("longitude"), "sensor_data[" + i + "].longitude");
            double intensity = requireFiniteNumber(entry.get("intensity"), "sensor_data[" + i + "].intensity");
            if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                throw new IllegalArgumentException(
                        "sensor_data[" + i + "] coordinates out of valid geographic range.");
            }
            Map<String, Object> sanitized = new LinkedHashMap<>();
            sanitized.put("latitude", lat);
            sanitized.put("longitude", lng);
            sanitized.put("intensity", intensity);
            sanitizedReadings.add(sanitized);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sensor_data", sanitizedReadings);
        payload.put("grid_resolution", gridResolution);

        String url = aiServerUrl + "/api/gis/interpolate";
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                    url,
                    HttpMethod.POST,
                    new HttpEntity<>(payload),
                    new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            Map<String, Object> body = response.getBody();
            if (body == null) {
                return unavailableSpatial(gridResolution, "AI spatial interpolation returned an empty response.");
            }
            body.putIfAbsent("status", "ok");
            return body;
        } catch (HttpStatusCodeException ex) {
            String detail = extractErrorMessage(
                    ex.getResponseBodyAsString(),
                    "Spatial interpolation service returned HTTP " + ex.getStatusCode().value() + ".");
            if (ex.getStatusCode().value() == 400) {
                throw new IllegalArgumentException(detail, ex);
            }
            Map<String, Object> parsed = parseMapBody(ex.getResponseBodyAsString());
            if (parsed != null && !parsed.isEmpty()) {
                parsed.putIfAbsent("status", "unavailable");
                parsed.putIfAbsent("gridResolution", gridResolution);
                return parsed;
            }
            log.warn("Flask GIS interpolation returned HTTP {}: {}", ex.getStatusCode().value(), detail);
            return unavailableSpatial(gridResolution, detail);
        } catch (ResourceAccessException ex) {
            log.warn("Flask GIS interpolation timed out or unreachable at {}: {}", url, ex.getMessage());
            return unavailableSpatial(gridResolution, "Spatial interpolation service timed out or could not be reached.");
        } catch (RestClientException ex) {
            log.warn("Flask GIS interpolation client error: {}", ex.getMessage());
            return unavailableSpatial(gridResolution, "Spatial interpolation service encountered a communication error.");
        }
    }

    public boolean isHealthy() {
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                    aiServerUrl + "/health",
                    HttpMethod.GET,
                    null,
                    new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            if (!response.getStatusCode().is2xxSuccessful()) {
                return false;
            }
            Map<String, Object> body = response.getBody();
            if (body == null) {
                return false;
            }
            Object status = body.get("status");
            if (status != null) {
                String text = status.toString();
                return "healthy".equalsIgnoreCase(text) || "ok".equalsIgnoreCase(text);
            }
            return Boolean.TRUE.equals(body.get("modelLoaded"));
        } catch (Exception ex) {
            log.debug("AI health check failed: {}", ex.getMessage());
            return false;
        }
    }

    private static double requireFiniteNumber(Object raw, String fieldName) {
        if (!(raw instanceof Number num) || raw instanceof Boolean) {
            throw new IllegalArgumentException(fieldName + " must be a finite numeric value.");
        }
        double value = num.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be a finite numeric value.");
        }
        return value;
    }

    private String extractErrorMessage(String rawBody, String fallback) {
        if (rawBody == null || rawBody.isBlank()) {
            return fallback;
        }
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            if (node.hasNonNull("error") && !node.get("error").asText().isBlank()) {
                return node.get("error").asText();
            }
            if (node.hasNonNull("message") && !node.get("message").asText().isBlank()) {
                return node.get("message").asText();
            }
        } catch (Exception ignored) {
            // Fall back to safe message when upstream returns non-JSON body
        }
        return fallback;
    }

    private Map<String, Object> parseMapBody(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(rawBody, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception ignored) {
            return null;
        }
    }

    private DeviceRecommendationDTO tryParseRecommendationBody(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(rawBody, DeviceRecommendationDTO.class);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Map<String, Object> unavailableLiveStatus(String message) {
        Map<String, Object> unavailable = new LinkedHashMap<>();
        unavailable.put("status", "unavailable");
        unavailable.put("isLive", false);
        unavailable.put("message", message);
        return unavailable;
    }

    private static Map<String, Object> unavailableSpatial(int gridResolution, String reason) {
        Map<String, Object> unavailable = new LinkedHashMap<>();
        unavailable.put("status", "unavailable");
        unavailable.put("error", reason);
        unavailable.put("gridResolution", gridResolution);
        unavailable.put("totalCells", 0);
        unavailable.put("hotspots", 0);
        unavailable.put("greenZones", 0);
        unavailable.put("grid", List.of());
        return unavailable;
    }

    private static DeviceRecommendationDTO unavailableRecommendation(
            String deviceType, int hours, String reason) {
        return DeviceRecommendationDTO.builder()
                .status("unavailable")
                .error(reason)
                .deviceType(deviceType)
                .planningWindowHours(hours)
                .isLive(false)
                .message(reason)
                .build();
    }
}

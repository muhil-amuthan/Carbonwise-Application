package com.carbonwise.provider.adapter;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.ProviderRegistryService;
import com.carbonwise.provider.spi.GridIntensityProvider;
import com.carbonwise.provider.util.ProviderFetchException;
import com.carbonwise.provider.util.ProviderRetryExecutor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Component
public class WattTimeAdapter implements GridIntensityProvider {

    /** Exact SI conversion: 1 lb CO2 / MWh = 0.45359237 g CO2 / kWh. */
    public static final double LBS_PER_MWH_TO_G_PER_KWH = 0.45359237;

    private final RestTemplate restTemplate;
    private final ProviderProperties properties;
    private final ProviderRegistryService registry;
    private final ProviderRetryExecutor retryExecutor;
    private final ObjectMapper objectMapper;

    private volatile String cachedToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    public WattTimeAdapter(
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
        return ProviderRegistryService.KEY_WATTTIME;
    }

    @Override
    public String displayName() {
        return "WattTime v3 MOER";
    }

    @Override
    public boolean isConfigured() {
        ProviderRegistryService.ResolvedCredential cred = registry.resolveCredential(providerKey());
        return cred.username() != null && !cred.username().isBlank()
                && cred.password() != null && !cred.password().isBlank();
    }

    @Override
    public boolean supportsRegion(String region) {
        String mapped = mapRegion(region);
        if (mapped == null) return false;
        Set<String> supported = registry.getSupportedRegions(providerKey());
        return supported.isEmpty() || supported.contains(mapped.toUpperCase(Locale.ROOT));
    }

    private String mapRegion(String region) {
        if (region == null || region.isBlank()) return null;
        String upper = region.trim().toUpperCase(Locale.ROOT);
        if ("UNSUPPORTED".equals(upper)) return null;
        if ("IN_NATIONAL_GRID_PROXY".equals(upper)) return "IND_IN";
        return upper;
    }

    @Override
    public ProviderDTO.GridObservation fetchCurrent(String region, Double latitude, Double longitude) {
        String wtRegion = mapRegion(region);
        if (wtRegion == null) {
            throw ProviderFetchException.error(400, "Unsupported region for WattTime.", false, null);
        }
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getWatttime().getBaseUrl());
        String token = getBearerToken(baseUrl);
        String url = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/v3/signal-index")
                .queryParam("region", wtRegion)
                .queryParam("signal_type", "co2_moer")
                .toUriString();

        JsonNode root = fetchWithBearer(url, token);
        JsonNode data = root.path("data");
        if (!data.isArray() || data.isEmpty()) {
            throw ProviderFetchException.error(404, "WattTime returned no signal-index data for region " + wtRegion + ".", false, null);
        }
        JsonNode latest = data.get(0);
        double lbsPerMwh = latest.path("value").asDouble(Double.NaN);
        if (!Double.isFinite(lbsPerMwh) || lbsPerMwh < 0.0) {
            throw ProviderFetchException.error(502, "WattTime returned invalid MOER value.", false, null);
        }
        String pointTime = latest.path("point_time").asText(Instant.now().toString());
        double gPerKwh = Math.round(lbsPerMwh * LBS_PER_MWH_TO_G_PER_KWH * 100.0) / 100.0;

        return ProviderDTO.GridObservation.builder()
                .region(region)
                .zone(wtRegion)
                .intensityGco2ePerKwh(gPerKwh)
                .classification("MEASURED")
                .provider(providerKey())
                .dataSource("WATTTIME_V3_CO2_MOER")
                .observedAt(normalizeUtc(pointTime))
                .fetchedAt(Instant.now().toString())
                .isLive(true)
                .stale(false)
                .sourceNote("WattTime v3 marginal co2_moer converted from lbs/MWh to gCO2e/kWh (" + wtRegion + ")")
                .status("ok")
                .build();
    }

    @Override
    public List<ProviderDTO.GridObservation> fetchHistory(String region, LocalDateTime start, LocalDateTime end) {
        String wtRegion = mapRegion(region);
        if (wtRegion == null) {
            throw ProviderFetchException.error(400, "Unsupported region for WattTime history.", false, null);
        }
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getWatttime().getBaseUrl());
        String token = getBearerToken(baseUrl);
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/v3/historical")
                .queryParam("region", wtRegion)
                .queryParam("signal_type", "co2_moer");
        if (start != null) builder.queryParam("start", start.toInstant(ZoneOffset.UTC).toString());
        if (end != null) builder.queryParam("end", end.toInstant(ZoneOffset.UTC).toString());

        JsonNode root = fetchWithBearer(builder.toUriString(), token);
        return parseSeries(root, region, wtRegion, "MEASURED", true);
    }

    @Override
    public List<ProviderDTO.GridObservation> fetchForecast(String region, int hours) {
        String wtRegion = mapRegion(region);
        if (wtRegion == null) return List.of();
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getWatttime().getBaseUrl());
        String token = getBearerToken(baseUrl);
        String url = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/v3/forecast")
                .queryParam("region", wtRegion)
                .queryParam("signal_type", "co2_moer")
                .queryParam("horizon_hours", Math.min(Math.max(hours, 1), 72))
                .toUriString();

        JsonNode root = fetchWithBearer(url, token);
        return parseSeries(root, region, wtRegion, "PREDICTED", false);
    }

    private List<ProviderDTO.GridObservation> parseSeries(
            JsonNode root, String region, String wtRegion, String classification, boolean isLive) {
        JsonNode data = root.path("data");
        if (!data.isArray()) return List.of();
        List<ProviderDTO.GridObservation> out = new ArrayList<>();
        for (JsonNode item : data) {
            if (!item.hasNonNull("value") || !item.get("value").isNumber()) continue;
            double lbs = item.get("value").asDouble();
            if (!Double.isFinite(lbs) || lbs < 0.0) continue;
            out.add(ProviderDTO.GridObservation.builder()
                    .region(region)
                    .zone(wtRegion)
                    .intensityGco2ePerKwh(Math.round(lbs * LBS_PER_MWH_TO_G_PER_KWH * 100.0) / 100.0)
                    .classification(classification)
                    .provider(providerKey())
                    .dataSource("WATTTIME_V3_CO2_MOER")
                    .observedAt(normalizeUtc(item.path("point_time").asText(null)))
                    .fetchedAt(Instant.now().toString())
                    .isLive(isLive)
                    .stale(false)
                    .sourceNote("WattTime v3 (" + wtRegion + ")")
                    .status("ok")
                    .build());
        }
        return out;
    }

    private String getBearerToken(String baseUrl) {
        if (cachedToken != null && Instant.now().isBefore(tokenExpiresAt)) {
            return cachedToken;
        }
        ProviderRegistryService.ResolvedCredential cred = registry.resolveCredential(providerKey());
        if (cred.username() == null || cred.username().isBlank()
                || cred.password() == null || cred.password().isBlank()) {
            throw ProviderFetchException.unconfigured("WATTTIME_USERNAME and WATTTIME_PASSWORD are not configured.");
        }
        long start = System.currentTimeMillis();
        try {
            String token = retryExecutor.execute(
                    providerKey(),
                    properties.getMaxRetries(),
                    properties.getRetryBackoffMs(),
                    () -> {
                        String basic = Base64.getEncoder().encodeToString(
                                (cred.username().trim() + ":" + cred.password().trim())
                                        .getBytes(StandardCharsets.UTF_8));
                        HttpHeaders headers = new HttpHeaders();
                        headers.set("Authorization", "Basic " + basic);
                        ResponseEntity<String> resp = restTemplate.exchange(
                                baseUrl + "/login", HttpMethod.GET, new HttpEntity<>(headers), String.class);
                        try {
                            JsonNode node = objectMapper.readTree(resp.getBody());
                            String tok = node.path("token").asText("");
                            if (tok.isBlank()) {
                                throw ProviderFetchException.authFailed(401, "WattTime login returned no token.", null);
                            }
                            return tok;
                        } catch (ProviderFetchException pfe) {
                            throw pfe;
                        } catch (Exception ex) {
                            throw ProviderFetchException.error(502, "WattTime login returned malformed JSON.", false, ex);
                        }
                    });
            cachedToken = token;
            tokenExpiresAt = Instant.now().plusSeconds(25 * 60); // WattTime tokens expire in 30m
            return token;
        } catch (ProviderFetchException ex) {
            registry.recordFailure(providerKey(), ex, System.currentTimeMillis() - start);
            throw ex;
        }
    }

    private JsonNode fetchWithBearer(String url, String token) {
        long start = System.currentTimeMillis();
        try {
            JsonNode result = retryExecutor.execute(
                    providerKey(),
                    properties.getMaxRetries(),
                    properties.getRetryBackoffMs(),
                    () -> {
                        HttpHeaders headers = new HttpHeaders();
                        headers.setBearerAuth(token);
                        ResponseEntity<String> resp = restTemplate.exchange(
                                url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
                        if (resp.getBody() == null || resp.getBody().isBlank()) {
                            throw ProviderFetchException.error(502, "WattTime returned an empty response.", true, null);
                        }
                        try {
                            return objectMapper.readTree(resp.getBody());
                        } catch (Exception ex) {
                            throw ProviderFetchException.error(502, "WattTime returned malformed JSON.", false, ex);
                        }
                    });
            registry.recordSuccess(providerKey(), System.currentTimeMillis() - start);
            return result;
        } catch (ProviderFetchException ex) {
            if (ex.getHttpStatus() != null && ex.getHttpStatus() == 401) {
                cachedToken = null;
                tokenExpiresAt = Instant.EPOCH;
            }
            registry.recordFailure(providerKey(), ex, System.currentTimeMillis() - start);
            throw ex;
        }
    }

    private static String normalizeUtc(String raw) {
        if (raw == null || raw.isBlank()) return Instant.now().toString();
        try {
            return Instant.parse(raw).toString();
        } catch (Exception ex) {
            try {
                return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC).toString();
            } catch (Exception ignored) {
                return raw;
            }
        }
    }
}

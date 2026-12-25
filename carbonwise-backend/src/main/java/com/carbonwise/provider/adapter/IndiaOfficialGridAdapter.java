package com.carbonwise.provider.adapter;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.ProviderRegistryService;
import com.carbonwise.provider.spi.GridIntensityProvider;
import com.carbonwise.provider.spi.RenewableProvider;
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

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Honest adapter for official Indian grid sources (CEA / data.gov.in / Grid-India JSON feeds).
 *
 * CarbonWise does NOT scrape portals or fabricate live Tamil Nadu / India measurements.
 * Configure INDIA_GRID_API_URL (and optional INDIA_GRID_API_KEY) to enable ingestion from
 * an authorized official JSON endpoint (supports standard CarbonWise JSON or data.gov.in records[]).
 */
@Slf4j
@Component
public class IndiaOfficialGridAdapter implements GridIntensityProvider, RenewableProvider {

    private final RestTemplate restTemplate;
    private final ProviderProperties properties;
    private final ProviderRegistryService registry;
    private final ProviderRetryExecutor retryExecutor;
    private final ObjectMapper objectMapper;

    public IndiaOfficialGridAdapter(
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
        return ProviderRegistryService.KEY_INDIA_OFFICIAL;
    }

    @Override
    public String displayName() {
        return "Official Indian Grid Feed (CEA / data.gov.in)";
    }

    @Override
    public boolean isConfigured() {
        String url = registry.getEffectiveBaseUrl(providerKey(), properties.getIndiaOfficialGrid().getBaseUrl());
        return url != null && !url.isBlank();
    }

    @Override
    public boolean supportsRegion(String region) {
        if (region == null || region.isBlank()) return true;
        String upper = region.trim().toUpperCase(Locale.ROOT);
        if ("UNSUPPORTED".equals(upper)) return false;
        Set<String> supported = registry.getSupportedRegions(providerKey());
        return supported.isEmpty() || supported.contains(upper) || upper.startsWith("IN");
    }

    @Override
    public ProviderDTO.GridObservation fetchCurrent(String region, Double latitude, Double longitude) {
        JsonNode payload = fetchConfiguredFeed();
        JsonNode row = extractLatestRow(payload);
        if (row == null) {
            throw ProviderFetchException.error(404, "Official Indian grid feed returned no records.", false, null);
        }
        Double intensity = readNumber(row, "carbonIntensity", "intensity_gco2e_per_kwh", "emission_factor_gco2e_kwh", "intensity");
        if (intensity == null || intensity < 0.0) {
            throw ProviderFetchException.error(502, "Official Indian grid feed did not contain a valid carbon intensity value.", false, null);
        }
        String ts = readText(row, "timestamp", "datetime", "observedAt", "date");
        String note = readText(row, "source", "source_note", "region");
        return ProviderDTO.GridObservation.builder()
                .region(region != null ? region : "IN_NATIONAL_GRID_PROXY")
                .zone(readText(row, "zone", "state", "region"))
                .intensityGco2ePerKwh(round2(intensity))
                .solarWindPercent(readNumber(row, "solarWindPercent", "solar_wind_percent"))
                .hydroPercent(readNumber(row, "hydroPercent", "hydro_percent"))
                .gasPercent(readNumber(row, "gasPercent", "gas_percent"))
                .coalPercent(readNumber(row, "coalPercent", "coal_percent"))
                .classification("ESTIMATED") // Official CEA/NPP feeds are typically published aggregates/factors
                .provider(providerKey())
                .dataSource("INDIA_OFFICIAL_GRID_FEED")
                .observedAt(ts != null ? ts : Instant.now().toString())
                .fetchedAt(Instant.now().toString())
                .isLive(false)
                .stale(false)
                .sourceNote(note != null ? note : "Configured official Indian grid JSON feed")
                .limitation("Official Indian grid datasets are typically regional/periodic aggregates rather than real-time sub-hourly telemetry.")
                .status("ok")
                .build();
    }

    @Override
    public List<ProviderDTO.GridObservation> fetchHistory(String region, LocalDateTime start, LocalDateTime end) {
        return List.of();
    }

    @Override
    public List<ProviderDTO.GridObservation> fetchForecast(String region, int hours) {
        return List.of();
    }

    @Override
    public ProviderDTO.RenewableSnapshotDTO fetchCurrentRenewable(String region, Double latitude, Double longitude) {
        JsonNode payload = fetchConfiguredFeed();
        JsonNode row = extractLatestRow(payload);
        if (row == null) {
            return ProviderDTO.RenewableSnapshotDTO.builder()
                    .region(region)
                    .classification("UNAVAILABLE")
                    .provider(providerKey())
                    .isLive(false)
                    .stale(false)
                    .status("unavailable")
                    .limitation("Official Indian grid feed returned no renewable records.")
                    .build();
        }
        Double renPct = readNumber(row, "renewablePercent", "renewable_percent", "renewable_share_percent");
        Double solarMw = readNumber(row, "solarMw", "solar_mw", "solar");
        Double windMw = readNumber(row, "windMw", "wind_mw", "wind");
        Double hydroMw = readNumber(row, "hydroMw", "hydro_mw", "hydro");
        Double totalMw = readNumber(row, "totalMw", "total_mw", "total");
        if (renPct == null && solarMw == null && windMw == null && hydroMw == null) {
            return ProviderDTO.RenewableSnapshotDTO.builder()
                    .region(region)
                    .classification("UNAVAILABLE")
                    .provider(providerKey())
                    .isLive(false)
                    .stale(false)
                    .status("unavailable")
                    .limitation("Official Indian grid feed did not include renewable generation fields.")
                    .build();
        }
        return ProviderDTO.RenewableSnapshotDTO.builder()
                .region(region)
                .classification("ESTIMATED")
                .renewablePercent(renPct != null ? round2(renPct) : null)
                .solarMw(solarMw != null ? round2(solarMw) : null)
                .windMw(windMw != null ? round2(windMw) : null)
                .hydroMw(hydroMw != null ? round2(hydroMw) : null)
                .totalMw(totalMw != null ? round2(totalMw) : null)
                .provider(providerKey())
                .observedAt(readText(row, "timestamp", "datetime", "date"))
                .fetchedAt(Instant.now().toString())
                .isLive(false)
                .stale(false)
                .sourceNote("Configured official Indian grid JSON feed (CEA / data.gov.in)")
                .limitation("Verify reporting cadence against the upstream official feed.")
                .status("ok")
                .build();
    }

    private JsonNode fetchConfiguredFeed() {
        String url = registry.getEffectiveBaseUrl(providerKey(), properties.getIndiaOfficialGrid().getBaseUrl());
        if (url == null || url.isBlank()) {
            throw ProviderFetchException.unconfigured(
                    "INDIA_GRID_API_URL is not configured. No unauthenticated real-time CEA/Grid-India API is assumed.");
        }
        ProviderRegistryService.ResolvedCredential cred = registry.resolveCredential(providerKey());
        long start = System.currentTimeMillis();
        try {
            JsonNode result = retryExecutor.execute(
                    providerKey(),
                    properties.getMaxRetries(),
                    properties.getRetryBackoffMs(),
                    () -> {
                        HttpHeaders headers = new HttpHeaders();
                        if (cred.apiKey() != null && !cred.apiKey().isBlank()) {
                            headers.set("X-API-Key", cred.apiKey().trim());
                        }
                        ResponseEntity<String> resp = restTemplate.exchange(
                                url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
                        if (resp.getBody() == null || resp.getBody().isBlank()) {
                            throw ProviderFetchException.error(502, "Official Indian grid feed returned an empty body.", true, null);
                        }
                        try {
                            return objectMapper.readTree(resp.getBody());
                        } catch (Exception ex) {
                            throw ProviderFetchException.error(502, "Official Indian grid feed returned malformed JSON.", false, ex);
                        }
                    });
            registry.recordSuccess(providerKey(), System.currentTimeMillis() - start);
            return result;
        } catch (ProviderFetchException ex) {
            registry.recordFailure(providerKey(), ex, System.currentTimeMillis() - start);
            throw ex;
        }
    }

    private static JsonNode extractLatestRow(JsonNode root) {
        if (root == null) return null;
        if (root.has("records") && root.get("records").isArray() && !root.get("records").isEmpty()) {
            return root.get("records").get(0);
        }
        if (root.isArray() && !root.isEmpty()) return root.get(0);
        return root.isObject() ? root : null;
    }

    private static Double readNumber(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode n = node.get(key);
            if (n != null && !n.isNull()) {
                if (n.isNumber()) {
                    double v = n.asDouble();
                    if (Double.isFinite(v)) return v;
                } else if (n.isTextual()) {
                    try {
                        double v = Double.parseDouble(n.asText().trim());
                        if (Double.isFinite(v)) return v;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return null;
    }

    private static String readText(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode n = node.get(key);
            if (n != null && !n.isNull() && !n.asText().isBlank()) {
                return n.asText().trim();
            }
        }
        return null;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}

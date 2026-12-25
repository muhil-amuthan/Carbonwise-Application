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
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Component
public class ElectricityMapsAdapter implements GridIntensityProvider, RenewableProvider {

    private final RestTemplate restTemplate;
    private final ProviderProperties properties;
    private final ProviderRegistryService registry;
    private final ProviderRetryExecutor retryExecutor;
    private final ObjectMapper objectMapper;

    public ElectricityMapsAdapter(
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
        return ProviderRegistryService.KEY_ELECTRICITY_MAPS;
    }

    @Override
    public String displayName() {
        return "Electricity Maps v3";
    }

    @Override
    public boolean isConfigured() {
        return registry.resolveCredential(providerKey()).isPresent();
    }

    @Override
    public boolean supportsRegion(String region) {
        String zone = mapZone(region);
        if (zone == null) return false;
        Set<String> supported = registry.getSupportedRegions(providerKey());
        return supported.isEmpty() || supported.contains(zone.toUpperCase(Locale.ROOT));
    }

    String mapZone(String region) {
        if (region == null || region.isBlank()) return "IN";
        String upper = region.trim().toUpperCase(Locale.ROOT);
        if ("IN_NATIONAL_GRID_PROXY".equals(upper)) return "IN";
        if ("UNSUPPORTED".equals(upper)) return null;
        return upper;
    }

    @Override
    public ProviderDTO.GridObservation fetchCurrent(String region, Double latitude, Double longitude) {
        String apiKey = requireApiKey();
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getElectricityMaps().getBaseUrl());
        String zone = mapZone(region);
        if (zone == null && latitude == null) {
            throw ProviderFetchException.error(400, "Unsupported region for Electricity Maps.", false, null);
        }

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/v3/carbon-intensity/latest");
        if (zone != null && !zone.isBlank()) {
            builder.queryParam("zone", zone);
        } else {
            builder.queryParam("lat", latitude).queryParam("lon", longitude);
        }
        String url = builder.toUriString();

        JsonNode root = fetchJson(url, apiKey);
        return parseIntensityNode(root, region, zone);
    }

    @Override
    public List<ProviderDTO.GridObservation> fetchHistory(String region, LocalDateTime start, LocalDateTime end) {
        String apiKey = requireApiKey();
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getElectricityMaps().getBaseUrl());
        String zone = mapZone(region);
        if (zone == null) {
            throw ProviderFetchException.error(400, "Unsupported region for Electricity Maps history.", false, null);
        }
        String url = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/v3/carbon-intensity/history")
                .queryParam("zone", zone)
                .toUriString();

        JsonNode root = fetchJson(url, apiKey);
        JsonNode arr = root.get("history");
        if (arr == null || !arr.isArray()) {
            return List.of();
        }
        List<ProviderDTO.GridObservation> out = new ArrayList<>();
        for (JsonNode item : arr) {
            ProviderDTO.GridObservation obs = parseIntensityNode(item, region, zone);
            if (obs.getIntensityGco2ePerKwh() == null || obs.getObservedAt() == null) continue;
            LocalDateTime ts = parseUtc(obs.getObservedAt());
            if (ts != null && start != null && ts.isBefore(start)) continue;
            if (ts != null && end != null && ts.isAfter(end)) continue;
            out.add(obs);
        }
        return out;
    }

    @Override
    public List<ProviderDTO.GridObservation> fetchForecast(String region, int hours) {
        // Electricity Maps free/standard carbon-intensity/latest does not expose guaranteed forecast
        // on all tiers without a dedicated forecast license; return empty so orchestrator falls back honestly.
        return List.of();
    }

    @Override
    public ProviderDTO.RenewableSnapshotDTO fetchCurrentRenewable(String region, Double latitude, Double longitude) {
        String apiKey = requireApiKey();
        String baseUrl = registry.getEffectiveBaseUrl(providerKey(), properties.getElectricityMaps().getBaseUrl());
        String zone = mapZone(region);
        if (zone == null) {
            throw ProviderFetchException.error(400, "Unsupported region for Electricity Maps power breakdown.", false, null);
        }
        String url = UriComponentsBuilder
                .fromHttpUrl(baseUrl + "/v3/power-breakdown/latest")
                .queryParam("zone", zone)
                .toUriString();

        JsonNode root = fetchJson(url, apiKey);
        double renewablePct = readOptionalDouble(root, "renewablePercentage");
        double fossilFreePct = readOptionalDouble(root, "fossilFreePercentage");
        boolean isEstimated = root.path("isEstimated").asBoolean(false);
        String dt = normalizeTimestamp(root.path("datetime").asText(null));

        JsonNode prod = root.path("powerProductionBreakdown");
        Double solarMw = readNullableNonNeg(prod, "solar");
        Double windMw = readNullableNonNeg(prod, "wind");
        Double hydroMw = readNullableNonNeg(prod, "hydro");
        Double totalMw = readNullableNonNeg(root, "powerProductionTotal");

        if (totalMw == null && prod.isObject()) {
            double sum = 0.0;
            boolean any = false;
            Iterator<JsonNode> it = prod.elements();
            while (it.hasNext()) {
                JsonNode n = it.next();
                if (n.isNumber() && n.asDouble() >= 0.0) {
                    sum += n.asDouble();
                    any = true;
                }
            }
            if (any && sum > 0.0) totalMw = sum;
        }

        Double solarPct = (solarMw != null && totalMw != null && totalMw > 0) ? round2(solarMw * 100.0 / totalMw) : null;
        Double windPct = (windMw != null && totalMw != null && totalMw > 0) ? round2(windMw * 100.0 / totalMw) : null;
        Double hydroPct = (hydroMw != null && totalMw != null && totalMw > 0) ? round2(hydroMw * 100.0 / totalMw) : null;

        boolean hasAnyMetric = !Double.isNaN(renewablePct) || !Double.isNaN(fossilFreePct) || solarPct != null || windPct != null || hydroPct != null;
        if (!hasAnyMetric) {
            return ProviderDTO.RenewableSnapshotDTO.builder()
                    .region(region)
                    .classification("UNAVAILABLE")
                    .provider(providerKey())
                    .isLive(false)
                    .stale(false)
                    .status("unavailable")
                    .limitation("Electricity Maps response did not include renewable generation fields.")
                    .build();
        }

        return ProviderDTO.RenewableSnapshotDTO.builder()
                .region(region)
                .classification(isEstimated ? "ESTIMATED" : "MEASURED")
                .renewablePercent(Double.isNaN(renewablePct) ? null : round2(renewablePct))
                .fossilFreePercent(Double.isNaN(fossilFreePct) ? null : round2(fossilFreePct))
                .solarPercent(solarPct)
                .windPercent(windPct)
                .hydroPercent(hydroPct)
                .solarMw(solarMw)
                .windMw(windMw)
                .hydroMw(hydroMw)
                .totalMw(totalMw != null ? round2(totalMw) : null)
                .provider(providerKey())
                .observedAt(dt)
                .fetchedAt(Instant.now().toString())
                .isLive(!isEstimated)
                .stale(false)
                .sourceNote("Electricity Maps v3 power-breakdown (" + zone + ")")
                .limitation(isEstimated ? "Marked estimated by Electricity Maps upstream." : null)
                .status("ok")
                .build();
    }

    private ProviderDTO.GridObservation parseIntensityNode(JsonNode node, String region, String fallbackZone) {
        double intensity = readOptionalDouble(node, "carbonIntensity");
        boolean isEstimated = node.path("isEstimated").asBoolean(false);
        String zone = node.path("zone").asText(fallbackZone);
        String dt = normalizeTimestamp(node.path("datetime").asText(null));
        boolean valid = !Double.isNaN(intensity) && Double.isFinite(intensity) && intensity >= 0.0;
        return ProviderDTO.GridObservation.builder()
                .region(region != null ? region : zone)
                .zone(zone)
                .intensityGco2ePerKwh(valid ? round2(intensity) : null)
                .classification(valid ? (isEstimated ? "ESTIMATED" : "MEASURED") : "UNAVAILABLE")
                .provider(providerKey())
                .dataSource("ELECTRICITY_MAPS_V3")
                .observedAt(dt)
                .fetchedAt(Instant.now().toString())
                .isLive(valid && !isEstimated)
                .stale(false)
                .sourceNote("Electricity Maps v3 zone=" + zone + (isEstimated ? " (estimated)" : " (live)"))
                .limitation(isEstimated ? "Electricity Maps flagged this value as estimated." : null)
                .status(valid ? "ok" : "unavailable")
                .build();
    }

    private JsonNode fetchJson(String url, String apiKey) {
        long start = System.currentTimeMillis();
        try {
            JsonNode result = retryExecutor.execute(
                    providerKey(),
                    properties.getMaxRetries(),
                    properties.getRetryBackoffMs(),
                    () -> {
                        HttpHeaders headers = new HttpHeaders();
                        headers.set("auth-token", apiKey);
                        ResponseEntity<String> resp = restTemplate.exchange(
                                url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
                        if (resp.getBody() == null || resp.getBody().isBlank()) {
                            throw ProviderFetchException.error(502, "Electricity Maps returned an empty response.", true, null);
                        }
                        try {
                            return objectMapper.readTree(resp.getBody());
                        } catch (Exception ex) {
                            throw ProviderFetchException.error(502, "Electricity Maps returned malformed JSON.", false, ex);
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
            throw ProviderFetchException.unconfigured("ELECTRICITY_MAPS_API_KEY is not configured.");
        }
        return cred.apiKey().trim();
    }

    private static double readOptionalDouble(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field) || !node.get(field).isNumber()) return Double.NaN;
        double v = node.get(field).asDouble();
        return Double.isFinite(v) ? v : Double.NaN;
    }

    private static Double readNullableNonNeg(JsonNode node, String field) {
        double v = readOptionalDouble(node, field);
        return (!Double.isNaN(v) && v >= 0.0) ? round2(v) : null;
    }

    private static String normalizeTimestamp(String raw) {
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

    private static LocalDateTime parseUtc(String iso) {
        try {
            return LocalDateTime.ofInstant(Instant.parse(iso), ZoneOffset.UTC);
        } catch (Exception ex) {
            return null;
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}

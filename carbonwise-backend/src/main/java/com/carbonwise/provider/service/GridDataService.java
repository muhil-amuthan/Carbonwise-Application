package com.carbonwise.provider.service;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.entity.CarbonIntensity;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.spi.GridIntensityProvider;
import com.carbonwise.provider.util.ProviderCache;
import com.carbonwise.provider.util.ProviderFetchException;
import com.carbonwise.repository.CarbonIntensityRepository;
import com.carbonwise.utils.CarbonCalculator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Service
public class GridDataService {

    private static final int MIN_AI_HISTORY = 25;

    private final List<GridIntensityProvider> providers;
    private final ProviderRegistryService registry;
    private final ProviderProperties properties;
    private final ProviderCache cache;
    private final CarbonIntensityRepository carbonIntensityRepository;
    private final CarbonCalculator carbonCalculator;
    private final WeatherDataService weatherDataService;
    private final AiServiceClient aiServiceClient;

    public GridDataService(
            List<GridIntensityProvider> providers,
            ProviderRegistryService registry,
            ProviderProperties properties,
            ProviderCache cache,
            CarbonIntensityRepository carbonIntensityRepository,
            CarbonCalculator carbonCalculator,
            WeatherDataService weatherDataService,
            AiServiceClient aiServiceClient) {
        this.providers = providers;
        this.registry = registry;
        this.properties = properties;
        this.cache = cache;
        this.carbonIntensityRepository = carbonIntensityRepository;
        this.carbonCalculator = carbonCalculator;
        this.weatherDataService = weatherDataService;
        this.aiServiceClient = aiServiceClient;
    }

    public ProviderDTO.GridObservation getCurrent(String region, Double latitude, Double longitude) {
        String effectiveRegion = normalizeRegion(region);
        String cacheKey = "grid:current:" + effectiveRegion;

        Optional<ProviderCache.Entry<ProviderDTO.GridObservation>> fresh = cache.getFresh(cacheKey);
        if (fresh.isPresent()) {
            return fresh.get().value();
        }

        List<String> failures = new ArrayList<>();
        for (GridIntensityProvider provider : orderedEnabledProviders()) {
            if (!provider.supportsRegion(effectiveRegion)) {
                failures.add(provider.providerKey() + ": region unsupported");
                continue;
            }
            if (!provider.isConfigured()) {
                failures.add(provider.providerKey() + ": unconfigured");
                continue;
            }
            try {
                ProviderDTO.GridObservation obs = provider.fetchCurrent(effectiveRegion, latitude, longitude);
                if (obs != null && obs.getIntensityGco2ePerKwh() != null) {
                    cache.put(cacheKey, obs, properties.getCacheTtlSeconds(), properties.getStaleAfterSeconds());
                    persistIfValid(obs);
                    return obs;
                }
            } catch (ProviderFetchException ex) {
                failures.add(provider.providerKey() + ": " + ex.getHealthStatus());
            }
        }

        // Fall back to cached entry marked stale if still present
        Optional<ProviderCache.Entry<ProviderDTO.GridObservation>> cached = cache.getAny(cacheKey);
        if (cached.isPresent()) {
            ProviderDTO.GridObservation staleCopy = copyWithStale(
                    cached.get().value(),
                    cached.get().isStale(Instant.now()),
                    "Serving cached reading because upstream provider refresh failed (" + String.join("; ", failures) + ").");
            return staleCopy;
        }

        // Fall back to latest recorded DB row (honestly marked stale/non-live when older than stale window)
        CarbonIntensity dbRow = findLatestDbRow(effectiveRegion);
        if (dbRow != null && dbRow.getIntensity() != null) {
            boolean isStale = dbRow.getTimestamp() == null
                    || Duration.between(dbRow.getTimestamp(), LocalDateTime.now(ZoneOffset.UTC)).abs().getSeconds()
                    > properties.getStaleAfterSeconds();
            String cls = dbRow.getClassification() != null ? dbRow.getClassification() : "ESTIMATED";
            return ProviderDTO.GridObservation.builder()
                    .region(dbRow.getRegion() != null ? dbRow.getRegion() : effectiveRegion)
                    .intensityGco2ePerKwh(dbRow.getIntensity())
                    .solarWindPercent(dbRow.getSolarWindPercent())
                    .hydroPercent(dbRow.getHydroPercent())
                    .gasPercent(dbRow.getGasPercent())
                    .coalPercent(dbRow.getCoalPercent())
                    .classification(cls)
                    .provider(dbRow.getSourceProvider() != null ? dbRow.getSourceProvider() : "DATABASE")
                    .dataSource("DATABASE_CARBON_INTENSITY")
                    .observedAt(dbRow.getTimestamp() != null ? dbRow.getTimestamp().toString() + "Z" : null)
                    .fetchedAt(dbRow.getFetchedAt() != null ? dbRow.getFetchedAt().toString() + "Z" : null)
                    .isLive(Boolean.TRUE.equals(dbRow.getIsLive()) && !isStale)
                    .stale(isStale)
                    .sourceNote("Recorded database observation")
                    .limitation(failures.isEmpty()
                            ? (isStale ? "Database reading is stale." : null)
                            : "Live providers unavailable (" + String.join("; ", failures) + ").")
                    .status("ok")
                    .build();
        }

        return ProviderDTO.GridObservation.builder()
                .region(effectiveRegion)
                .classification("UNAVAILABLE")
                .provider("NONE")
                .dataSource("NONE")
                .isLive(false)
                .stale(false)
                .status("unavailable")
                .limitation(failures.isEmpty()
                        ? "No live grid carbon-intensity provider is enabled or configured for this region."
                        : "Grid data unavailable: " + String.join("; ", failures))
                .build();
    }

    public ProviderDTO.GridSeriesResponse getHistory(String region, LocalDateTime start, LocalDateTime end) {
        String effectiveRegion = normalizeRegion(region);
        LocalDateTime effectiveEnd = end != null ? end : LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime effectiveStart = start != null ? start : effectiveEnd.minusHours(24);
        if (!effectiveEnd.isAfter(effectiveStart)) {
            throw new IllegalArgumentException("end must be after start");
        }

        List<String> failures = new ArrayList<>();
        for (GridIntensityProvider provider : orderedEnabledProviders()) {
            if (!provider.supportsRegion(effectiveRegion) || !provider.isConfigured()) continue;
            try {
                List<ProviderDTO.GridObservation> pts = provider.fetchHistory(effectiveRegion, effectiveStart, effectiveEnd);
                if (pts != null && !pts.isEmpty()) {
                    return ProviderDTO.GridSeriesResponse.builder()
                            .region(effectiveRegion)
                            .classification(pts.get(0).getClassification())
                            .provider(provider.providerKey())
                            .dataSource(pts.get(0).getDataSource())
                            .isLive(Boolean.TRUE.equals(pts.get(0).getIsLive()))
                            .stale(false)
                            .count(pts.size())
                            .status("ok")
                            .points(pts)
                            .build();
                }
            } catch (ProviderFetchException ex) {
                failures.add(provider.providerKey() + ": " + ex.getHealthStatus());
            }
        }

        // Fall back to DB rows within window
        List<CarbonIntensity> dbRows = carbonIntensityRepository
                .findByTimestampBetween(effectiveStart, effectiveEnd).stream()
                .filter(r -> r.getRegion() == null || r.getRegion().equalsIgnoreCase(effectiveRegion))
                .toList();
        if (!dbRows.isEmpty()) {
            List<ProviderDTO.GridObservation> pts = dbRows.stream()
                    .map(r -> ProviderDTO.GridObservation.builder()
                            .region(r.getRegion() != null ? r.getRegion() : effectiveRegion)
                            .intensityGco2ePerKwh(r.getIntensity())
                            .solarWindPercent(r.getSolarWindPercent())
                            .hydroPercent(r.getHydroPercent())
                            .gasPercent(r.getGasPercent())
                            .coalPercent(r.getCoalPercent())
                            .classification(r.getClassification() != null ? r.getClassification() : "MEASURED")
                            .provider(r.getSourceProvider() != null ? r.getSourceProvider() : "DATABASE")
                            .dataSource("DATABASE_CARBON_INTENSITY")
                            .observedAt(r.getTimestamp() != null ? r.getTimestamp().toString() + "Z" : null)
                            .isLive(Boolean.TRUE.equals(r.getIsLive()))
                            .stale(false)
                            .status("ok")
                            .build())
                    .toList();
            return ProviderDTO.GridSeriesResponse.builder()
                    .region(effectiveRegion)
                    .classification("MEASURED")
                    .provider("DATABASE")
                    .dataSource("DATABASE_CARBON_INTENSITY")
                    .isLive(false)
                    .stale(false)
                    .count(pts.size())
                    .status("ok")
                    .limitation(failures.isEmpty() ? null : "External history unavailable: " + String.join("; ", failures))
                    .points(pts)
                    .build();
        }

        return ProviderDTO.GridSeriesResponse.builder()
                .region(effectiveRegion)
                .classification("UNAVAILABLE")
                .provider("NONE")
                .dataSource("NONE")
                .isLive(false)
                .stale(false)
                .count(0)
                .status("unavailable")
                .limitation("No historical grid intensity data available for this region and window.")
                .points(List.of())
                .build();
    }

    public ProviderDTO.GridSeriesResponse getForecast(String region, Double latitude, Double longitude, int hours) {
        if (!Set.of(1, 6, 12, 24).contains(hours)) {
            throw new IllegalArgumentException("hours must be one of 1, 6, 12, 24");
        }
        String effectiveRegion = normalizeRegion(region);

        // 1. Prefer live provider native forecast if configured (e.g. WattTime v3 /forecast)
        for (GridIntensityProvider provider : orderedEnabledProviders()) {
            if (!provider.supportsRegion(effectiveRegion) || !provider.isConfigured()) continue;
            try {
                List<ProviderDTO.GridObservation> pts = provider.fetchForecast(effectiveRegion, hours);
                if (pts != null && !pts.isEmpty()) {
                    return ProviderDTO.GridSeriesResponse.builder()
                            .region(effectiveRegion)
                            .classification("PREDICTED")
                            .provider(provider.providerKey())
                            .dataSource(pts.get(0).getDataSource())
                            .isLive(false)
                            .stale(false)
                            .weatherEnriched(false)
                            .weatherSource("NONE")
                            .count(pts.size())
                            .status("ok")
                            .limitation("Upstream provider marginal forecast (not local telemetry).")
                            .points(pts)
                            .build();
                }
            } catch (ProviderFetchException ex) {
                log.debug("Provider forecast unavailable from {}: {}", provider.providerKey(), ex.getMessage());
            }
        }

        // 2. For India national proxy, use CarbonWise RF model (optionally enriched with validated live weather + >=25h live grid history)
        if ("IN_NATIONAL_GRID_PROXY".equalsIgnoreCase(effectiveRegion) || effectiveRegion.startsWith("IN")) {
            Map<String, Object> liveContext = tryBuildAiLiveContext(effectiveRegion, latitude, longitude, hours);
            boolean weatherEnriched = liveContext != null;
            try {
                PredictionDTO pred = weatherEnriched
                        ? aiServiceClient.getPredictionWithContext(hours, liveContext)
                        : aiServiceClient.getPrediction(hours);
                if (pred != null && pred.getDataPoints() != null && !pred.getDataPoints().isEmpty()) {
                    List<ProviderDTO.GridObservation> pts = pred.getDataPoints().stream()
                            .map(dp -> ProviderDTO.GridObservation.builder()
                                    .region(effectiveRegion)
                                    .intensityGco2ePerKwh(dp.getPredictedIntensity())
                                    .classification("PREDICTED")
                                    .provider("CARBONWISE_AI_RF")
                                    .dataSource(weatherEnriched ? "LIVE_CONTEXT_RF_MODEL" : "HISTORICAL_DATASET_RF_PROXY")
                                    .observedAt(dp.getTime())
                                    .fetchedAt(Instant.now().toString())
                                    .isLive(false)
                                    .stale(false)
                                    .sourceNote("RandomForestRegressor strategy=" + dp.getForecastStrategy())
                                    .status("ok")
                                    .build())
                            .toList();
                    return ProviderDTO.GridSeriesResponse.builder()
                            .region(effectiveRegion)
                            .classification("PREDICTED")
                            .provider("CARBONWISE_AI_RF")
                            .dataSource(pred.getDataSource())
                            .isLive(false)
                            .stale(false)
                            .weatherEnriched(weatherEnriched)
                            .weatherSource(weatherEnriched ? "OPENWEATHERMAP" : "HISTORICAL_CONSTANT")
                            .count(pts.size())
                            .status("ok")
                            .limitation(weatherEnriched
                                    ? "RF forecast seeded with validated live grid history and OpenWeatherMap temperature/humidity."
                                    : "RF forecast seeded from historical All-India National Grid proxy dataset with constant historical weather (no live weather/25h grid history feed active).")
                            .points(pts)
                            .build();
                }
            } catch (AiServiceUnavailableException | IllegalArgumentException ex) {
                log.debug("AI forecast fallback failed: {}", ex.getMessage());
            }
        }

        return ProviderDTO.GridSeriesResponse.builder()
                .region(effectiveRegion)
                .classification("UNAVAILABLE")
                .provider("NONE")
                .dataSource("NONE")
                .isLive(false)
                .stale(false)
                .weatherEnriched(false)
                .weatherSource("NONE")
                .count(0)
                .status("unavailable")
                .limitation("No live forecast provider or supported AI forecast is available for this region.")
                .points(List.of())
                .build();
    }

    /**
     * Only supplies context to Flask POST /api/prediction/{hours}h when ALL required validated inputs exist:
     * 1) Live OpenWeatherMap temperature & humidity, AND
     * 2) At least 25 contiguous live hourly grid carbon-intensity readings in DB.
     */
    private Map<String, Object> tryBuildAiLiveContext(
            String region, Double latitude, Double longitude, int hours) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<CarbonIntensity> rows = carbonIntensityRepository
                .findByTimestampBetween(now.minusHours(48), now).stream()
                .filter(r -> r.getIntensity() != null && r.getTimestamp() != null
                        && Boolean.TRUE.equals(r.getIsLive())
                        && (r.getRegion() == null || r.getRegion().equalsIgnoreCase(region)))
                .sorted(Comparator.comparing(CarbonIntensity::getTimestamp))
                .toList();
        if (rows.size() < MIN_AI_HISTORY) {
            return null;
        }
        ProviderDTO.WeatherObservationDTO weather = weatherDataService.getCurrent(latitude, longitude, region);
        if (weather == null || !"ok".equals(weather.getStatus())
                || weather.getTemperatureC() == null || weather.getHumidityPercent() == null
                || !Boolean.TRUE.equals(weather.getIsLive())) {
            return null;
        }
        List<Double> history = rows.subList(rows.size() - MIN_AI_HISTORY, rows.size()).stream()
                .map(CarbonIntensity::getIntensity)
                .toList();
        Map<String, Object> ctx = new LinkedHashMap<>();
        ctx.put("timestamp", rows.get(rows.size() - 1).getTimestamp().toString() + "Z");
        ctx.put("temperature", weather.getTemperatureC());
        ctx.put("humidity", weather.getHumidityPercent());
        ctx.put("intensity_history", history);
        ctx.put("is_live", true);
        ctx.put("data_source", "live_provider_with_openweathermap");
        return ctx;
    }

    private List<GridIntensityProvider> orderedEnabledProviders() {
        List<String> keys = registry.getOrderedProviderKeys("GRID");
        Map<String, GridIntensityProvider> byKey = new HashMap<>();
        for (GridIntensityProvider p : providers) {
            byKey.put(p.providerKey(), p);
        }
        List<GridIntensityProvider> ordered = new ArrayList<>();
        for (String key : keys) {
            if (registry.isEnabled(key) && byKey.containsKey(key)) {
                ordered.add(byKey.get(key));
            }
        }
        return ordered;
    }

    private void persistIfValid(ProviderDTO.GridObservation obs) {
        try {
            LocalDateTime observed = parseUtc(obs.getObservedAt());
            double sw = obs.getSolarWindPercent() != null ? clampPct(obs.getSolarWindPercent()) : 0.0;
            double hy = obs.getHydroPercent() != null ? clampPct(obs.getHydroPercent()) : 0.0;
            double ga = obs.getGasPercent() != null ? clampPct(obs.getGasPercent()) : 0.0;
            double co = obs.getCoalPercent() != null ? clampPct(obs.getCoalPercent()) : 0.0;
            carbonIntensityRepository.save(CarbonIntensity.builder()
                    .intensity(obs.getIntensityGco2ePerKwh())
                    .solarWindPercent(sw)
                    .hydroPercent(hy)
                    .gasPercent(ga)
                    .coalPercent(co)
                    .region(obs.getRegion())
                    .timestamp(observed)
                    .status(carbonCalculator.getCarbonStatus(obs.getIntensityGco2ePerKwh()))
                    .sourceProvider(obs.getProvider())
                    .classification(obs.getClassification())
                    .isLive(Boolean.TRUE.equals(obs.getIsLive()))
                    .fetchedAt(LocalDateTime.now(ZoneOffset.UTC))
                    .build());
        } catch (Exception ex) {
            log.debug("Skipped persisting grid observation: {}", ex.getMessage());
        }
    }

    private CarbonIntensity findLatestDbRow(String region) {
        List<CarbonIntensity> regional = carbonIntensityRepository.findByRegion(region);
        return regional.stream()
                .filter(r -> r.getTimestamp() != null && r.getIntensity() != null)
                .max(Comparator.comparing(CarbonIntensity::getTimestamp))
                .orElse(null);
    }

    private static ProviderDTO.GridObservation copyWithStale(
            ProviderDTO.GridObservation src, boolean isStale, String note) {
        return ProviderDTO.GridObservation.builder()
                .region(src.getRegion())
                .zone(src.getZone())
                .intensityGco2ePerKwh(src.getIntensityGco2ePerKwh())
                .solarWindPercent(src.getSolarWindPercent())
                .hydroPercent(src.getHydroPercent())
                .gasPercent(src.getGasPercent())
                .coalPercent(src.getCoalPercent())
                .classification(src.getClassification())
                .provider(src.getProvider())
                .dataSource(src.getDataSource())
                .observedAt(src.getObservedAt())
                .fetchedAt(src.getFetchedAt())
                .isLive(false)
                .stale(true)
                .sourceNote(src.getSourceNote())
                .limitation(note)
                .status(isStale ? "stale" : "ok")
                .build();
    }

    private String normalizeRegion(String region) {
        if (region == null || region.isBlank()) {
            return properties.getDefaultRegion();
        }
        return region.trim().toUpperCase(Locale.ROOT);
    }

    private static LocalDateTime parseUtc(String iso) {
        try {
            return LocalDateTime.ofInstant(Instant.parse(iso), ZoneOffset.UTC);
        } catch (Exception ex) {
            return LocalDateTime.now(ZoneOffset.UTC);
        }
    }

    private static double clampPct(double v) {
        return Math.max(0.0, Math.min(100.0, v));
    }
}

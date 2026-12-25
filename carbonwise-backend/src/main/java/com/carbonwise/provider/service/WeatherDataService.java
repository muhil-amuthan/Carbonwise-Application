package com.carbonwise.provider.service;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.entity.WeatherObservation;
import com.carbonwise.provider.repository.WeatherObservationRepository;
import com.carbonwise.provider.spi.WeatherProvider;
import com.carbonwise.provider.util.ProviderCache;
import com.carbonwise.provider.util.ProviderFetchException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Service
public class WeatherDataService {

    private final WeatherProvider weatherProvider;
    private final ProviderRegistryService registry;
    private final ProviderProperties properties;
    private final ProviderCache cache;
    private final WeatherObservationRepository repository;

    public WeatherDataService(
            WeatherProvider weatherProvider,
            ProviderRegistryService registry,
            ProviderProperties properties,
            ProviderCache cache,
            WeatherObservationRepository repository) {
        this.weatherProvider = weatherProvider;
        this.registry = registry;
        this.properties = properties;
        this.cache = cache;
        this.repository = repository;
    }

    public ProviderDTO.WeatherObservationDTO getCurrent(Double latitude, Double longitude, String region) {
        double lat = latitude != null ? latitude : properties.getDefaultLatitude();
        double lng = longitude != null ? longitude : properties.getDefaultLongitude();
        validateCoords(lat, lng);
        String effectiveRegion = normalizeRegion(region);
        String cacheKey = "weather:current:" + effectiveRegion + ":" + round2(lat) + ":" + round2(lng);

        Optional<ProviderCache.Entry<ProviderDTO.WeatherObservationDTO>> fresh = cache.getFresh(cacheKey);
        if (fresh.isPresent()) return fresh.get().value();

        String failure = null;
        if (!registry.isEnabled(weatherProvider.providerKey())) {
            failure = "OpenWeatherMap provider is disabled.";
        } else if (!weatherProvider.isConfigured()) {
            failure = "OPENWEATHERMAP_API_KEY is not configured.";
        } else {
            try {
                ProviderDTO.WeatherObservationDTO obs = weatherProvider.fetchCurrent(lat, lng, effectiveRegion);
                if (obs != null && "ok".equals(obs.getStatus())) {
                    cache.put(cacheKey, obs, properties.getCacheTtlSeconds(), properties.getStaleAfterSeconds());
                    persistObservation(obs);
                    return obs;
                }
            } catch (ProviderFetchException ex) {
                failure = ex.getHealthStatus() + ": " + ex.getMessage();
            }
        }

        Optional<ProviderCache.Entry<ProviderDTO.WeatherObservationDTO>> cached = cache.getAny(cacheKey);
        if (cached.isPresent()) {
            ProviderDTO.WeatherObservationDTO prev = cached.get().value();
            return ProviderDTO.WeatherObservationDTO.builder()
                    .region(prev.getRegion())
                    .latitude(prev.getLatitude())
                    .longitude(prev.getLongitude())
                    .observationType("CURRENT")
                    .temperatureC(prev.getTemperatureC())
                    .humidityPercent(prev.getHumidityPercent())
                    .windSpeedMs(prev.getWindSpeedMs())
                    .cloudCoveragePercent(prev.getCloudCoveragePercent())
                    .weatherCondition(prev.getWeatherCondition())
                    .weatherDescription(prev.getWeatherDescription())
                    .observedAt(prev.getObservedAt())
                    .fetchedAt(prev.getFetchedAt())
                    .provider(prev.getProvider())
                    .classification(prev.getClassification())
                    .isLive(false)
                    .stale(true)
                    .limitation("Cached weather observation; refresh failed (" + failure + ").")
                    .status("stale")
                    .build();
        }

        Optional<WeatherObservation> dbOpt =
                repository.findTopByRegionAndObservationTypeOrderByObservedAtDesc(effectiveRegion, "CURRENT");
        if (dbOpt.isPresent()) {
            WeatherObservation row = dbOpt.get();
            boolean isStale = Duration.between(row.getObservedAt(), LocalDateTime.now(ZoneOffset.UTC)).abs().getSeconds()
                    > properties.getStaleAfterSeconds();
            return ProviderDTO.WeatherObservationDTO.builder()
                    .region(row.getRegion())
                    .latitude(row.getLatitude())
                    .longitude(row.getLongitude())
                    .observationType(row.getObservationType())
                    .temperatureC(row.getTemperatureC())
                    .humidityPercent(row.getHumidityPercent())
                    .windSpeedMs(row.getWindSpeedMs())
                    .cloudCoveragePercent(row.getCloudCoveragePercent())
                    .weatherCondition(row.getWeatherCondition())
                    .weatherDescription(row.getWeatherDescription())
                    .observedAt(row.getObservedAt().toString() + "Z")
                    .fetchedAt(row.getFetchedAt().toString() + "Z")
                    .provider(row.getProvider())
                    .classification(row.getClassification())
                    .isLive(false)
                    .stale(isStale)
                    .limitation("Recorded weather observation; live refresh unavailable (" + failure + ").")
                    .status(isStale ? "stale" : "ok")
                    .build();
        }

        return ProviderDTO.WeatherObservationDTO.builder()
                .region(effectiveRegion)
                .latitude(lat)
                .longitude(lng)
                .observationType("CURRENT")
                .provider("NONE")
                .classification("UNAVAILABLE")
                .isLive(false)
                .stale(false)
                .limitation(failure != null ? failure : "Weather data unavailable.")
                .status("unavailable")
                .build();
    }

    public ProviderDTO.WeatherForecastResponse getForecast(Double latitude, Double longitude, String region, int hours) {
        if (hours < 3 || hours > 120) {
            throw new IllegalArgumentException("hours must be between 3 and 120");
        }
        double lat = latitude != null ? latitude : properties.getDefaultLatitude();
        double lng = longitude != null ? longitude : properties.getDefaultLongitude();
        validateCoords(lat, lng);
        String effectiveRegion = normalizeRegion(region);
        String cacheKey = "weather:forecast:" + effectiveRegion + ":" + round2(lat) + ":" + round2(lng) + ":" + hours;

        Optional<ProviderCache.Entry<ProviderDTO.WeatherForecastResponse>> fresh = cache.getFresh(cacheKey);
        if (fresh.isPresent()) return fresh.get().value();

        String failure = null;
        if (!registry.isEnabled(weatherProvider.providerKey())) {
            failure = "OpenWeatherMap provider is disabled.";
        } else if (!weatherProvider.isConfigured()) {
            failure = "OPENWEATHERMAP_API_KEY is not configured.";
        } else {
            try {
                ProviderDTO.WeatherForecastResponse resp = weatherProvider.fetchForecast(lat, lng, effectiveRegion, hours);
                if (resp != null && resp.getPoints() != null && !resp.getPoints().isEmpty()) {
                    cache.put(cacheKey, resp, properties.getCacheTtlSeconds(), properties.getStaleAfterSeconds());
                    return resp;
                }
            } catch (ProviderFetchException ex) {
                failure = ex.getHealthStatus() + ": " + ex.getMessage();
            }
        }

        return ProviderDTO.WeatherForecastResponse.builder()
                .region(effectiveRegion)
                .latitude(lat)
                .longitude(lng)
                .provider("NONE")
                .isLive(false)
                .stale(false)
                .status("unavailable")
                .limitation(failure != null ? failure : "Weather forecast unavailable.")
                .points(List.of())
                .build();
    }

    private void persistObservation(ProviderDTO.WeatherObservationDTO obs) {
        try {
            repository.save(WeatherObservation.builder()
                    .provider(obs.getProvider())
                    .region(obs.getRegion())
                    .latitude(obs.getLatitude())
                    .longitude(obs.getLongitude())
                    .observationType(obs.getObservationType())
                    .temperatureC(obs.getTemperatureC())
                    .humidityPercent(obs.getHumidityPercent())
                    .windSpeedMs(obs.getWindSpeedMs())
                    .cloudCoveragePercent(obs.getCloudCoveragePercent())
                    .weatherCondition(obs.getWeatherCondition())
                    .weatherDescription(obs.getWeatherDescription())
                    .observedAt(parseUtc(obs.getObservedAt()))
                    .fetchedAt(LocalDateTime.now(ZoneOffset.UTC))
                    .isLive(Boolean.TRUE.equals(obs.getIsLive()))
                    .classification(obs.getClassification())
                    .build());
        } catch (Exception ex) {
            log.debug("Skipped persisting weather observation: {}", ex.getMessage());
        }
    }

    private static void validateCoords(double lat, double lng) {
        if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("latitude must be between -90 and 90");
        }
        if (!Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("longitude must be between -180 and 180");
        }
    }

    private String normalizeRegion(String region) {
        if (region == null || region.isBlank()) return properties.getDefaultRegion();
        return region.trim().toUpperCase(Locale.ROOT);
    }

    private static LocalDateTime parseUtc(String iso) {
        try {
            return LocalDateTime.ofInstant(Instant.parse(iso), ZoneOffset.UTC);
        } catch (Exception ex) {
            return LocalDateTime.now(ZoneOffset.UTC);
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}

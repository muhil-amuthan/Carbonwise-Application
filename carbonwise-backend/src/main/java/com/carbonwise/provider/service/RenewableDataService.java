package com.carbonwise.provider.service;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.entity.RenewableSnapshot;
import com.carbonwise.provider.repository.RenewableSnapshotRepository;
import com.carbonwise.provider.spi.RenewableProvider;
import com.carbonwise.provider.util.ProviderCache;
import com.carbonwise.provider.util.ProviderFetchException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Service
public class RenewableDataService {

    private final List<RenewableProvider> providers;
    private final ProviderRegistryService registry;
    private final ProviderProperties properties;
    private final ProviderCache cache;
    private final RenewableSnapshotRepository repository;

    public RenewableDataService(
            List<RenewableProvider> providers,
            ProviderRegistryService registry,
            ProviderProperties properties,
            ProviderCache cache,
            RenewableSnapshotRepository repository) {
        this.providers = providers;
        this.registry = registry;
        this.properties = properties;
        this.cache = cache;
        this.repository = repository;
    }

    public ProviderDTO.RenewableSnapshotDTO getCurrent(String region, Double latitude, Double longitude) {
        String effectiveRegion = (region == null || region.isBlank())
                ? properties.getDefaultRegion()
                : region.trim().toUpperCase(Locale.ROOT);
        String cacheKey = "renewable:current:" + effectiveRegion;

        Optional<ProviderCache.Entry<ProviderDTO.RenewableSnapshotDTO>> fresh = cache.getFresh(cacheKey);
        if (fresh.isPresent()) return fresh.get().value();

        List<String> failures = new ArrayList<>();
        for (RenewableProvider provider : orderedEnabledProviders()) {
            if (!provider.supportsRegion(effectiveRegion)) {
                failures.add(provider.providerKey() + ": region unsupported");
                continue;
            }
            if (!provider.isConfigured()) {
                failures.add(provider.providerKey() + ": unconfigured");
                continue;
            }
            try {
                ProviderDTO.RenewableSnapshotDTO snap = provider.fetchCurrentRenewable(effectiveRegion, latitude, longitude);
                if (snap != null && "ok".equals(snap.getStatus())) {
                    cache.put(cacheKey, snap, properties.getCacheTtlSeconds(), properties.getStaleAfterSeconds());
                    persistSnapshot(snap);
                    return snap;
                }
            } catch (ProviderFetchException ex) {
                failures.add(provider.providerKey() + ": " + ex.getHealthStatus());
            }
        }

        Optional<ProviderCache.Entry<ProviderDTO.RenewableSnapshotDTO>> cached = cache.getAny(cacheKey);
        if (cached.isPresent()) {
            ProviderDTO.RenewableSnapshotDTO prev = cached.get().value();
            return ProviderDTO.RenewableSnapshotDTO.builder()
                    .region(prev.getRegion())
                    .classification(prev.getClassification())
                    .renewablePercent(prev.getRenewablePercent())
                    .fossilFreePercent(prev.getFossilFreePercent())
                    .solarPercent(prev.getSolarPercent())
                    .windPercent(prev.getWindPercent())
                    .hydroPercent(prev.getHydroPercent())
                    .otherRenewablePercent(prev.getOtherRenewablePercent())
                    .solarMw(prev.getSolarMw())
                    .windMw(prev.getWindMw())
                    .hydroMw(prev.getHydroMw())
                    .totalMw(prev.getTotalMw())
                    .provider(prev.getProvider())
                    .observedAt(prev.getObservedAt())
                    .fetchedAt(prev.getFetchedAt())
                    .isLive(false)
                    .stale(true)
                    .sourceNote(prev.getSourceNote())
                    .limitation("Cached renewable snapshot; refresh unavailable (" + String.join("; ", failures) + ").")
                    .status("stale")
                    .build();
        }

        Optional<RenewableSnapshot> dbOpt = repository.findTopByRegionOrderByObservedAtDesc(effectiveRegion);
        if (dbOpt.isPresent()) {
            RenewableSnapshot row = dbOpt.get();
            boolean isStale = Duration.between(row.getObservedAt(), LocalDateTime.now(ZoneOffset.UTC)).abs().getSeconds()
                    > properties.getStaleAfterSeconds();
            return ProviderDTO.RenewableSnapshotDTO.builder()
                    .region(row.getRegion())
                    .classification(row.getClassification())
                    .renewablePercent(row.getRenewablePercent())
                    .fossilFreePercent(row.getFossilFreePercent())
                    .solarPercent(row.getSolarPercent())
                    .windPercent(row.getWindPercent())
                    .hydroPercent(row.getHydroPercent())
                    .otherRenewablePercent(row.getOtherRenewablePercent())
                    .solarMw(row.getSolarMw())
                    .windMw(row.getWindMw())
                    .hydroMw(row.getHydroMw())
                    .totalMw(row.getTotalMw())
                    .provider(row.getProvider())
                    .observedAt(row.getObservedAt().toString() + "Z")
                    .fetchedAt(row.getFetchedAt().toString() + "Z")
                    .isLive(false)
                    .stale(isStale)
                    .sourceNote(row.getSourceNote())
                    .limitation("Recorded snapshot; live provider unavailable (" + String.join("; ", failures) + ").")
                    .status(isStale ? "stale" : "ok")
                    .build();
        }

        return ProviderDTO.RenewableSnapshotDTO.builder()
                .region(effectiveRegion)
                .classification("UNAVAILABLE")
                .provider("NONE")
                .isLive(false)
                .stale(false)
                .status("unavailable")
                .limitation(failures.isEmpty()
                        ? "No renewable energy provider is enabled or configured for this region."
                        : "Renewable data unavailable: " + String.join("; ", failures))
                .build();
    }

    private List<RenewableProvider> orderedEnabledProviders() {
        List<String> gridKeys = registry.getOrderedProviderKeys("GRID");
        Map<String, RenewableProvider> byKey = new HashMap<>();
        for (RenewableProvider p : providers) {
            byKey.put(p.providerKey(), p);
        }
        List<RenewableProvider> ordered = new ArrayList<>();
        for (String key : gridKeys) {
            if (registry.isEnabled(key) && byKey.containsKey(key)) {
                ordered.add(byKey.get(key));
            }
        }
        return ordered;
    }

    private void persistSnapshot(ProviderDTO.RenewableSnapshotDTO snap) {
        try {
            repository.save(RenewableSnapshot.builder()
                    .provider(snap.getProvider())
                    .region(snap.getRegion())
                    .classification(snap.getClassification())
                    .renewablePercent(snap.getRenewablePercent())
                    .fossilFreePercent(snap.getFossilFreePercent())
                    .solarPercent(snap.getSolarPercent())
                    .windPercent(snap.getWindPercent())
                    .hydroPercent(snap.getHydroPercent())
                    .otherRenewablePercent(snap.getOtherRenewablePercent())
                    .solarMw(snap.getSolarMw())
                    .windMw(snap.getWindMw())
                    .hydroMw(snap.getHydroMw())
                    .totalMw(snap.getTotalMw())
                    .sourceNote(snap.getSourceNote())
                    .observedAt(parseUtc(snap.getObservedAt()))
                    .fetchedAt(LocalDateTime.now(ZoneOffset.UTC))
                    .isLive(Boolean.TRUE.equals(snap.getIsLive()))
                    .build());
        } catch (Exception ex) {
            log.debug("Skipped persisting renewable snapshot: {}", ex.getMessage());
        }
    }

    private static LocalDateTime parseUtc(String iso) {
        try {
            return LocalDateTime.ofInstant(Instant.parse(iso), ZoneOffset.UTC);
        } catch (Exception ex) {
            return LocalDateTime.now(ZoneOffset.UTC);
        }
    }
}

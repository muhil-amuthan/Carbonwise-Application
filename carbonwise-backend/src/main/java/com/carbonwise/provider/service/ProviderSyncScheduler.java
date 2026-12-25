package com.carbonwise.provider.service;

import com.carbonwise.provider.config.ProviderProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Optional background synchronization scheduler.
 * Disabled by default (PROVIDER_SYNC_ENABLED=false) so local/test runs make zero outbound calls.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProviderSyncScheduler {

    private final ProviderProperties properties;
    private final GridDataService gridDataService;
    private final WeatherDataService weatherDataService;
    private final RenewableDataService renewableDataService;

    @Scheduled(fixedDelayString = "${providers.sync-fixed-delay-ms:900000}", initialDelay = 60000)
    public void scheduledSync() {
        if (!properties.isSyncEnabled()) {
            return;
        }
        String region = properties.getDefaultRegion();
        double lat = properties.getDefaultLatitude();
        double lng = properties.getDefaultLongitude();
        log.info("Running scheduled external data provider sync for region={}", region);
        gridDataService.getCurrent(region, lat, lng);
        weatherDataService.getCurrent(lat, lng, region);
        renewableDataService.getCurrent(region, lat, lng);
    }
}

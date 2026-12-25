package com.carbonwise.provider.spi;

import com.carbonwise.provider.dto.ProviderDTO;

import java.time.LocalDateTime;
import java.util.List;

public interface GridIntensityProvider {
    String providerKey();
    String displayName();
    boolean supportsRegion(String region);
    boolean isConfigured();
    ProviderDTO.GridObservation fetchCurrent(String region, Double latitude, Double longitude);
    List<ProviderDTO.GridObservation> fetchHistory(String region, LocalDateTime start, LocalDateTime end);
    List<ProviderDTO.GridObservation> fetchForecast(String region, int hours);
}

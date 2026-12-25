package com.carbonwise.provider.spi;

import com.carbonwise.provider.dto.ProviderDTO;

public interface WeatherProvider {
    String providerKey();
    String displayName();
    boolean isConfigured();
    ProviderDTO.WeatherObservationDTO fetchCurrent(Double latitude, Double longitude, String region);
    ProviderDTO.WeatherForecastResponse fetchForecast(Double latitude, Double longitude, String region, int hours);
}

package com.carbonwise.utils;

import com.carbonwise.dto.CarbonEmissionDTO;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GridRegionResolver {

    public static final String REGION_INDIA_PROXY = "IN_NATIONAL_GRID_PROXY";
    public static final String REGION_UNSUPPORTED = "UNSUPPORTED";

    /**
     * Resolves a supported grid region purely from coordinates (or fallback country).
     * Never infers electricity consumption from GPS coordinates.
     */
    public String resolveRegion(Double latitude, Double longitude, String country) {
        if (latitude != null && longitude != null) {
            if (latitude >= 6.5 && latitude <= 37.5 && longitude >= 68.0 && longitude <= 97.5) {
                return REGION_INDIA_PROXY;
            }
            return REGION_UNSUPPORTED;
        }
        if (country != null && country.trim().equalsIgnoreCase("India")) {
            return REGION_INDIA_PROXY;
        }
        return REGION_UNSUPPORTED;
    }

    public boolean isSupported(String regionCode) {
        return REGION_INDIA_PROXY.equals(regionCode);
    }

    public String getLabel(String regionCode) {
        if (REGION_INDIA_PROXY.equals(regionCode)) {
            return "All-India National Grid Proxy";
        }
        return "Unsupported Grid Region";
    }

    public String getNote(String regionCode) {
        if (REGION_INDIA_PROXY.equals(regionCode)) {
            return "Uses All-India National Grid proxy (no Tamil Nadu-only live feed connected). "
                + "GPS coordinates identify grid region only and never infer electricity consumption.";
        }
        return "No supported grid carbon-intensity provider is configured for this location. "
            + "You may supply a verified intensity factor manually in the Carbon Calculator.";
    }

    public List<CarbonEmissionDTO.GridRegionInfo> listRegions() {
        return List.of(
            CarbonEmissionDTO.GridRegionInfo.builder()
                .code(REGION_INDIA_PROXY)
                .label(getLabel(REGION_INDIA_PROXY))
                .supported(true)
                .dataSource("DATABASE_CARBON_INTENSITY / AI_RF_FORECAST_PROXY")
                .isLive(false)
                .note(getNote(REGION_INDIA_PROXY))
                .build(),
            CarbonEmissionDTO.GridRegionInfo.builder()
                .code(REGION_UNSUPPORTED)
                .label(getLabel(REGION_UNSUPPORTED))
                .supported(false)
                .dataSource("NONE")
                .isLive(false)
                .note(getNote(REGION_UNSUPPORTED))
                .build()
        );
    }
}

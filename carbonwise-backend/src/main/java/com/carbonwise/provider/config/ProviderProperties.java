package com.carbonwise.provider.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "providers")
public class ProviderProperties {
    private boolean syncEnabled = false;
    private String defaultRegion = "IN_NATIONAL_GRID_PROXY";
    private double defaultLatitude = 13.0827;
    private double defaultLongitude = 80.2707;
    private long cacheTtlSeconds = 300;
    private long staleAfterSeconds = 3600;
    private int maxRetries = 2;
    private long retryBackoffMs = 400;
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 10000;
    private int rateLimitPerMinute = 60;
    private String encryptionKey = "";

    private ElectricityMaps electricityMaps = new ElectricityMaps();
    private WattTime watttime = new WattTime();
    private IndiaOfficialGrid indiaOfficialGrid = new IndiaOfficialGrid();
    private OpenWeatherMap openweathermap = new OpenWeatherMap();

    @Data
    public static class ElectricityMaps {
        private boolean enabled = false;
        private String baseUrl = "https://api.electricitymap.org";
        private String apiKey = "";
        private String supportedZones = "IN-SO,IN-NO,IN-WE,IN-EA,IN-NE,IN";
    }

    @Data
    public static class WattTime {
        private boolean enabled = false;
        private String baseUrl = "https://api.watttime.org";
        private String username = "";
        private String password = "";
        private String supportedRegions = "CAISO_NORTH,PJM_RO,ERCOT_EAST,IND_IN";
    }

    @Data
    public static class IndiaOfficialGrid {
        private boolean enabled = false;
        private String baseUrl = "";
        private String apiKey = "";
        private String supportedRegions = "IN_NATIONAL_GRID_PROXY,IN-SO,IN-NO,IN-WE,IN-EA,IN-NE";
    }

    @Data
    public static class OpenWeatherMap {
        private boolean enabled = false;
        private String baseUrl = "https://api.openweathermap.org";
        private String apiKey = "";
    }
}

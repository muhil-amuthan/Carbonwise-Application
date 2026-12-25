package com.carbonwise.provider.dto;

import lombok.*;

import java.util.List;

public class ProviderDTO {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class GridObservation {
        private String region;
        private String zone;
        private Double intensityGco2ePerKwh;
        private Double solarWindPercent;
        private Double hydroPercent;
        private Double gasPercent;
        private Double coalPercent;
        /** MEASURED | ESTIMATED | PREDICTED | UNAVAILABLE */
        private String classification;
        private String provider;
        private String dataSource;
        private String observedAt;
        private String fetchedAt;
        private Boolean isLive;
        private Boolean stale;
        private String sourceNote;
        private String limitation;
        private String status;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class GridSeriesResponse {
        private String region;
        private String classification;
        private String provider;
        private String dataSource;
        private Boolean isLive;
        private Boolean stale;
        private Boolean weatherEnriched;
        private String weatherSource;
        private Integer count;
        private String limitation;
        private String status;
        private List<GridObservation> points;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class WeatherObservationDTO {
        private String region;
        private Double latitude;
        private Double longitude;
        private String observationType; // CURRENT | FORECAST
        private Double temperatureC;
        private Double humidityPercent;
        private Double windSpeedMs;
        private Double cloudCoveragePercent;
        private String weatherCondition;
        private String weatherDescription;
        private String observedAt;
        private String fetchedAt;
        private String provider;
        /** MEASURED | ESTIMATED | FORECAST | UNAVAILABLE */
        private String classification;
        private Boolean isLive;
        private Boolean stale;
        private String limitation;
        private String status;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class WeatherForecastResponse {
        private String region;
        private Double latitude;
        private Double longitude;
        private String provider;
        private Boolean isLive;
        private Boolean stale;
        private String status;
        private String limitation;
        private List<WeatherObservationDTO> points;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class RenewableSnapshotDTO {
        private String region;
        /** MEASURED | ESTIMATED | FORECAST | UNAVAILABLE */
        private String classification;
        private Double renewablePercent;
        private Double fossilFreePercent;
        private Double solarPercent;
        private Double windPercent;
        private Double hydroPercent;
        private Double otherRenewablePercent;
        private Double solarMw;
        private Double windMw;
        private Double hydroMw;
        private Double totalMw;
        private String provider;
        private String observedAt;
        private String fetchedAt;
        private Boolean isLive;
        private Boolean stale;
        private String sourceNote;
        private String limitation;
        private String status;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ProviderStatusDTO {
        private String providerKey;
        private String category;
        private String displayName;
        private Boolean enabled;
        private Boolean preferred;
        private Integer priority;
        private String baseUrl;
        private List<String> supportedRegions;
        private Integer refreshIntervalSeconds;
        private Integer timeoutMs;
        private String credentialEnvKey;
        private Boolean credentialConfigured;
        /** ENV_VAR | ENCRYPTED_DB | NONE */
        private String credentialSource;
        private String status;
        private String lastAttemptAt;
        private String lastSuccessAt;
        private Integer lastErrorCode;
        private String lastErrorMessage;
        private Integer consecutiveFailures;
        private Long latencyMs;
        private Integer rateLimitRemaining;
        private String rateLimitResetAt;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProviderConfigUpdateRequest {
        private Boolean enabled;
        private Boolean preferred;
        private Integer priority;
        private String baseUrl;
        private String supportedRegions;
        private Integer refreshIntervalSeconds;
        private Integer timeoutMs;
    }

    /** Write-only request DTO; values are never logged or returned in API responses. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProviderCredentialRequest {
        private String apiKey;
        private String username;
        private String password;

        @Override
        public String toString() {
            return "ProviderCredentialRequest[REDACTED]";
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ProviderAuditLogDTO {
        private Long id;
        private String actorUserId;
        private String providerKey;
        private String action;
        private String details;
        private String createdAt;
    }
}

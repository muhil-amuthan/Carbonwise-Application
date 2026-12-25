package com.carbonwise.dto;

import lombok.*;

import java.util.List;

public class CarbonEmissionDTO {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CalculationRequest {
        private String householdId;
        private Double consumptionKwh;
        private String periodStart;
        private String periodEnd;
        /** Optional user-supplied intensity (gCO2e/kWh); always labeled ESTIMATED / USER_SUPPLIED. */
        private Double carbonIntensityGco2ePerKwh;
        private String region;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CalculationEntry {
        private String consumptionId;
        private String entryType;
        private String periodStart;
        private String periodEnd;
        private Double consumptionKwh;
        private Double carbonIntensityGco2ePerKwh;
        private Double emissionKgCo2e;
        private String formula;
        /** MEASURED | ESTIMATED | PREDICTED | UNAVAILABLE */
        private String classification;
        private String gridRegion;
        private String intensitySource;
        private String intensityTimestamp;
        private Boolean matchedExactTimestamp;
        private Boolean isLive;
        private String limitation;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class HouseholdSummary {
        private String householdId;
        private String householdName;
        private String gridRegion;
        private Boolean gridRegionSupported;
        private String gridRegionNote;
        private Double totalConsumptionKwh;
        private Double calculatedConsumptionKwh;
        private Double totalEmissionKgCo2e;
        private Double measuredEmissionKgCo2e;
        private Double estimatedEmissionKgCo2e;
        private Double predictedEmissionKgCo2e;
        private Integer entryCount;
        private Integer unavailableCount;
        private String formula;
        private Boolean isLive;
        private String limitation;
        private List<CalculationEntry> entries;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class GridRegionInfo {
        private String code;
        private String label;
        private Boolean supported;
        private String dataSource;
        private Boolean isLive;
        private String note;
    }
}

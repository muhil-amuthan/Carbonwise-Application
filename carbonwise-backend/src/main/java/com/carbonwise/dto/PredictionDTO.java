package com.carbonwise.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class PredictionDTO {
    private String id;
    private String status;
    private String error;
    private String predictedAt;
    private String referenceTimestamp;
    private String dataSource;
    private Boolean isLive;
    private String gridScope;
    private Boolean weatherAssumedConstant;
    private String modelType;
    private List<String> features;
    private List<Integer> directHorizonsUsed;
    private List<DataPoint> dataPoints;
    private String bestChargingTime;
    private String bestApplianceTime;
    private String recommendation;
    private String recommendationStatus;
    private Double baselineIntensity;
    private String baselineMethod;
    private Double estimatedCarbonSavingPercent;
    private RecommendationDetails recommendationDetails;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DataPoint {
        private String time;
        private Double predictedIntensity;
        /** Inter-tree spread (gCO2eq/kWh) emitted by the Random Forest inference API. */
        private Double predictionStd;
        /**
         * Deprecated legacy field; stays null unless explicitly provided by an upstream feed.
         * Never fabricated or derived from predictionStd.
         */
        @Deprecated
        private Double confidence;
        private Integer horizonHours;
        private Boolean isRecursive;
        private String forecastStrategy;
        private String modelArtifact;
        private String weatherSource;
        private Map<String, Double> blendWeights;
        private Double directModelPrediction;
        private Double persistencePrediction;
        private Double blendedPrediction;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RecommendationDetails {
        private String status;
        @JsonAlias("best_charging_time")
        private String bestChargingTime;
        @JsonAlias("best_appliance_time")
        private String bestApplianceTime;
        @JsonAlias("best_hour")
        private RecommendationWindow bestHour;
        @JsonAlias("ev_charger")
        private RecommendationWindow evCharger;
        @JsonAlias("appliance")
        private RecommendationWindow applianceWindow;
        private BaselineInfo baseline;
        @JsonAlias("estimated_carbon_saving_percent")
        private Double estimatedCarbonSavingPercent;
        @JsonAlias("estimated_carbon_saving_gco2eq_kwh")
        private Double estimatedCarbonSavingGco2eqPerKwh;
        @JsonAlias("planning_window_hours")
        private Integer planningWindowHours;
        @JsonAlias("text")
        private String summary;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RecommendationWindow {
        private String window;
        private String startTime;
        private String endTime;
        private Integer durationHours;
        private Double averageIntensity;
        private Double baselineIntensity;
        private String baselineMethod;
        private Double savingGco2eqPerKwh;
        private Double estimatedCarbonSavingPercent;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BaselineInfo {
        private String method;
        private Double intensity;
        private String unit;
        private Integer hoursConsidered;
    }
}

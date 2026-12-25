package com.carbonwise.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class PredictionDTO {
    private String id;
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
    private Map<String, Object> recommendationDetails;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DataPoint {
        private String time;
        private Double predictedIntensity;
        private Integer horizonHours;
        private Boolean isRecursive;
        private String forecastStrategy;
        private String modelArtifact;
        private String weatherSource;
        private Double predictionStd;
        private Map<String, Double> blendWeights;
        private Double directModelPrediction;
        private Double persistencePrediction;
        private Double blendedPrediction;
        /** Legacy optional field; null when Flask emits predictionStd instead. */
        private Double confidence;
    }
}

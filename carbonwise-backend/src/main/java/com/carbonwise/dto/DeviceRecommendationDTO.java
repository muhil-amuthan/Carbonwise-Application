package com.carbonwise.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class DeviceRecommendationDTO {
    private String status;
    private String error;
    private String deviceType;
    private Integer durationHours;
    private String priority;
    private Boolean usedDefaultProfile;
    private String idealWindow;
    private String nextAvailable;
    private String startTime;
    private String endTime;
    private Double averageIntensity;
    @JsonAlias("baseline_intensity")
    private Double baselineIntensity;
    @JsonAlias("baseline_method")
    private String baselineMethod;
    @JsonAlias({"estimatedCarbonSavingGco2eqPerKwh", "estimated_carbon_saving_gco2eq_kwh"})
    private Double savingGco2eqPerKwh;
    @JsonAlias("estimated_carbon_saving_percent")
    private Double estimatedCarbonSavingPercent;
    private String estimatedCarbonSaving;
    @JsonAlias("planning_window_hours")
    private Integer planningWindowHours;
    private String message;
    private Boolean isLive;
    private String dataSource;
    private String referenceTimestamp;
    private String gridScope;
}

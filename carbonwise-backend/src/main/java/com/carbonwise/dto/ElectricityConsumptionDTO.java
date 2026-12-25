package com.carbonwise.dto;

import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ElectricityConsumptionDTO {
    private String id;
    private String householdId;
    private String userId;
    private String entryType;
    private Double consumptionKwh;
    private Double meterReading;
    private Double previousMeterReading;
    private String periodStart;
    private String periodEnd;
    private String readingSource;
    private String meterId;
    private String notes;
    private String createdAt;
    private CarbonEmissionDTO.CalculationEntry emission;
}

package com.carbonwise.service;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.dto.CarbonEmissionDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.entity.CarbonIntensity;
import com.carbonwise.entity.ElectricityConsumption;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.carbonwise.repository.CarbonIntensityRepository;
import com.carbonwise.utils.CarbonCalculator;
import com.carbonwise.utils.GridRegionResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CarbonCalculationServiceTest {

    @Mock
    private CarbonIntensityRepository carbonIntensityRepository;

    @Mock
    private AiServiceClient aiServiceClient;

    private CarbonCalculationService service() {
        return new CarbonCalculationService(
            carbonIntensityRepository,
            aiServiceClient,
            new CarbonCalculator(),
            new GridRegionResolver()
        );
    }

    @Test
    void computesMeasuredEmissionsFromMatchingDatabaseWindow() {
        CarbonCalculationService svc = service();
        LocalDateTime start = LocalDateTime.of(2026, 12, 20, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 21, 0, 0);
        ElectricityConsumption entry = ElectricityConsumption.builder()
            .id("ec-1").entryType("DAILY").consumptionKwh(10.0)
            .periodStart(start).periodEnd(end).build();

        when(carbonIntensityRepository.findByTimestampBetween(start, end)).thenReturn(List.of(
            CarbonIntensity.builder().intensity(500.0).region("IN_NATIONAL_GRID_PROXY").timestamp(start.plusHours(6)).build(),
            CarbonIntensity.builder().intensity(700.0).region("IN_NATIONAL_GRID_PROXY").timestamp(start.plusHours(18)).build()
        ));

        CarbonEmissionDTO.CalculationEntry res = svc.calculateForConsumption(entry, "IN_NATIONAL_GRID_PROXY");
        assertEquals("MEASURED", res.getClassification());
        assertEquals(600.0, res.getCarbonIntensityGco2ePerKwh());
        assertEquals(6.0, res.getEmissionKgCo2e()); // 10 kWh * 600 / 1000
        assertTrue(Boolean.TRUE.equals(res.getMatchedExactTimestamp()));
    }

    @Test
    void fallsBackToPredictedProxyWhenNoDbRowExists() {
        CarbonCalculationService svc = service();
        LocalDateTime start = LocalDateTime.of(2026, 12, 20, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 21, 0, 0);
        ElectricityConsumption entry = ElectricityConsumption.builder()
            .id("ec-2").entryType("DAILY").consumptionKwh(5.0)
            .periodStart(start).periodEnd(end).build();

        when(carbonIntensityRepository.findByTimestampBetween(start, end)).thenReturn(List.of());
        when(carbonIntensityRepository.findByRegion("IN_NATIONAL_GRID_PROXY")).thenReturn(List.of());
        when(carbonIntensityRepository.findTopByOrderByTimestampDesc()).thenReturn(Optional.empty());
        when(aiServiceClient.getPrediction(1)).thenReturn(PredictionDTO.builder()
            .referenceTimestamp("2026-12-18T22:00:00")
            .dataPoints(List.of(PredictionDTO.DataPoint.builder().predictedIntensity(716.38).build()))
            .build());

        CarbonEmissionDTO.CalculationEntry res = svc.calculateForConsumption(entry, "IN_NATIONAL_GRID_PROXY");
        assertEquals("PREDICTED", res.getClassification());
        assertEquals(3.5819, res.getEmissionKgCo2e()); // 5 * 716.38 / 1000
        assertFalse(Boolean.TRUE.equals(res.getIsLive()));
        assertEquals("AI_RF_FORECAST_PROXY", res.getIntensitySource());
    }

    @Test
    void returnsHonestUnavailableForUnsupportedRegionOrMissingData() {
        CarbonCalculationService svc = service();
        ElectricityConsumption entry = ElectricityConsumption.builder()
            .id("ec-3").entryType("DAILY").consumptionKwh(10.0)
            .periodStart(LocalDateTime.of(2026, 12, 20, 0, 0))
            .periodEnd(LocalDateTime.of(2026, 12, 21, 0, 0)).build();

        CarbonEmissionDTO.CalculationEntry unsupported = svc.calculateForConsumption(entry, "UNSUPPORTED");
        assertEquals("UNAVAILABLE", unsupported.getClassification());
        assertNull(unsupported.getEmissionKgCo2e());

        when(carbonIntensityRepository.findByTimestampBetween(any(), any())).thenReturn(List.of());
        when(carbonIntensityRepository.findByRegion("IN_NATIONAL_GRID_PROXY")).thenReturn(List.of());
        when(carbonIntensityRepository.findTopByOrderByTimestampDesc()).thenReturn(Optional.empty());
        when(aiServiceClient.getPrediction(1)).thenThrow(new AiServiceUnavailableException("down"));

        CarbonEmissionDTO.CalculationEntry unavailable = svc.calculateForConsumption(entry, "IN_NATIONAL_GRID_PROXY");
        assertEquals("UNAVAILABLE", unavailable.getClassification());
        assertNull(unavailable.getEmissionKgCo2e());
    }

    @Test
    void rejectsNegativeConsumptionInFormula() {
        CarbonCalculator calc = new CarbonCalculator();
        assertThrows(IllegalArgumentException.class, () -> calc.calculateCarbonFootprint(-1.0, 500.0));
        assertThrows(IllegalArgumentException.class, () -> calc.calculateCarbonFootprint(10.0, -50.0));
        assertEquals(7.1638, calc.calculateCarbonFootprint(10.0, 716.38), 1e-6);
    }
}

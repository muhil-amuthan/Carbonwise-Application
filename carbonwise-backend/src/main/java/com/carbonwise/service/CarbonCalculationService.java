package com.carbonwise.service;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.dto.CarbonEmissionDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.entity.CarbonIntensity;
import com.carbonwise.entity.ElectricityConsumption;
import com.carbonwise.entity.Household;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.carbonwise.repository.CarbonIntensityRepository;
import com.carbonwise.utils.CarbonCalculator;
import com.carbonwise.utils.GridRegionResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CarbonCalculationService {

    private final CarbonIntensityRepository carbonIntensityRepository;
    private final AiServiceClient aiServiceClient;
    private final CarbonCalculator carbonCalculator;
    private final GridRegionResolver gridRegionResolver;

    /**
     * Calculates emissions for a single electricity consumption record using strictly honest data:
     * 1. MEASURED  - DB carbon_intensity readings overlapping [periodStart, periodEnd] for region.
     * 2. ESTIMATED - Nearest DB carbon_intensity reading for region (outside exact window).
     * 3. PREDICTED - Flask RF 1h forecast (only for IN_NATIONAL_GRID_PROXY when no DB row exists).
     * 4. UNAVAILABLE - Never fabricates a number when no supported regional intensity is available.
     */
    public CarbonEmissionDTO.CalculationEntry calculateForConsumption(
            ElectricityConsumption entry,
            String gridRegion) {
        return calculateForPeriod(
            entry.getId(),
            entry.getEntryType(),
            entry.getConsumptionKwh(),
            entry.getPeriodStart(),
            entry.getPeriodEnd(),
            gridRegion,
            null
        );
    }

    public CarbonEmissionDTO.CalculationEntry calculateForPeriod(
            String consumptionId,
            String entryType,
            double consumptionKwh,
            LocalDateTime periodStart,
            LocalDateTime periodEnd,
            String gridRegion,
            Double userSuppliedIntensity) {
        String effectiveRegion = (gridRegion == null || gridRegion.isBlank())
            ? GridRegionResolver.REGION_UNSUPPORTED
            : gridRegion;

        if (userSuppliedIntensity != null) {
            double emissions = round4(carbonCalculator.calculateCarbonFootprint(consumptionKwh, userSuppliedIntensity));
            return CarbonEmissionDTO.CalculationEntry.builder()
                .consumptionId(consumptionId)
                .entryType(entryType)
                .periodStart(periodStart != null ? periodStart.toString() : null)
                .periodEnd(periodEnd != null ? periodEnd.toString() : null)
                .consumptionKwh(round4(consumptionKwh))
                .carbonIntensityGco2ePerKwh(round2(userSuppliedIntensity))
                .emissionKgCo2e(emissions)
                .formula(CarbonCalculator.FORMULA)
                .classification("ESTIMATED")
                .gridRegion(effectiveRegion)
                .intensitySource("USER_SUPPLIED")
                .intensityTimestamp(null)
                .matchedExactTimestamp(false)
                .isLive(false)
                .limitation("Calculated using a user-supplied carbon intensity factor; not a verified live grid feed.")
                .build();
        }

        if (!gridRegionResolver.isSupported(effectiveRegion)) {
            return CarbonEmissionDTO.CalculationEntry.builder()
                .consumptionId(consumptionId)
                .entryType(entryType)
                .periodStart(periodStart != null ? periodStart.toString() : null)
                .periodEnd(periodEnd != null ? periodEnd.toString() : null)
                .consumptionKwh(round4(consumptionKwh))
                .carbonIntensityGco2ePerKwh(null)
                .emissionKgCo2e(null)
                .formula(CarbonCalculator.FORMULA)
                .classification("UNAVAILABLE")
                .gridRegion(effectiveRegion)
                .intensitySource("NONE")
                .intensityTimestamp(null)
                .matchedExactTimestamp(false)
                .isLive(false)
                .limitation("No supported regional carbon-intensity provider is configured for this location.")
                .build();
        }

        // 1. Exact / window-matched DB readings (MEASURED)
        if (periodStart != null && periodEnd != null) {
            List<CarbonIntensity> windowRows = filterByRegion(
                carbonIntensityRepository.findByTimestampBetween(periodStart, periodEnd),
                effectiveRegion
            );
            if (!windowRows.isEmpty()) {
                double avgIntensity = windowRows.stream()
                    .mapToDouble(CarbonIntensity::getIntensity)
                    .average()
                    .orElse(0.0);
                CarbonIntensity latestInWindow = windowRows.stream()
                    .max(Comparator.comparing(CarbonIntensity::getTimestamp))
                    .orElse(windowRows.get(0));
                boolean isFreshLive = Duration.between(latestInWindow.getTimestamp(), LocalDateTime.now()).abs().toMinutes() <= 60;
                double emissions = round4(carbonCalculator.calculateCarbonFootprint(consumptionKwh, avgIntensity));
                return CarbonEmissionDTO.CalculationEntry.builder()
                    .consumptionId(consumptionId)
                    .entryType(entryType)
                    .periodStart(periodStart.toString())
                    .periodEnd(periodEnd.toString())
                    .consumptionKwh(round4(consumptionKwh))
                    .carbonIntensityGco2ePerKwh(round2(avgIntensity))
                    .emissionKgCo2e(emissions)
                    .formula(CarbonCalculator.FORMULA)
                    .classification("MEASURED")
                    .gridRegion(effectiveRegion)
                    .intensitySource("DATABASE_CARBON_INTENSITY")
                    .intensityTimestamp(latestInWindow.getTimestamp().toString())
                    .matchedExactTimestamp(true)
                    .isLive(isFreshLive)
                    .limitation(windowRows.size() > 1
                        ? "Averaged across " + windowRows.size() + " recorded grid intensity rows within the consumption period."
                        : "Matched to a recorded grid intensity reading within the consumption period.")
                    .build();
            }
        }

        // 2. Nearest recorded DB reading for region (ESTIMATED)
        List<CarbonIntensity> regionalRows = filterByRegion(
            carbonIntensityRepository.findByRegion(effectiveRegion),
            effectiveRegion
        );
        if (regionalRows.isEmpty()) {
            carbonIntensityRepository.findTopByOrderByTimestampDesc().ifPresent(regionalRows::add);
        }
        if (!regionalRows.isEmpty()) {
            LocalDateTime anchor = periodStart != null ? periodStart : LocalDateTime.now();
            CarbonIntensity nearest = regionalRows.stream()
                .filter(r -> r.getTimestamp() != null && r.getIntensity() != null)
                .min(Comparator.comparingLong(r -> Math.abs(Duration.between(r.getTimestamp(), anchor).toSeconds())))
                .orElse(null);
            if (nearest != null) {
                double emissions = round4(carbonCalculator.calculateCarbonFootprint(consumptionKwh, nearest.getIntensity()));
                return CarbonEmissionDTO.CalculationEntry.builder()
                    .consumptionId(consumptionId)
                    .entryType(entryType)
                    .periodStart(periodStart != null ? periodStart.toString() : null)
                    .periodEnd(periodEnd != null ? periodEnd.toString() : null)
                    .consumptionKwh(round4(consumptionKwh))
                    .carbonIntensityGco2ePerKwh(round2(nearest.getIntensity()))
                    .emissionKgCo2e(emissions)
                    .formula(CarbonCalculator.FORMULA)
                    .classification("ESTIMATED")
                    .gridRegion(effectiveRegion)
                    .intensitySource("DATABASE_CARBON_INTENSITY_NEAREST")
                    .intensityTimestamp(nearest.getTimestamp().toString())
                    .matchedExactTimestamp(false)
                    .isLive(false)
                    .limitation("No reading matched the exact consumption period; estimated using nearest recorded row (" + nearest.getTimestamp() + ").")
                    .build();
            }
        }

        // 3. Fallback to Flask RF forecast proxy ONLY for IN_NATIONAL_GRID_PROXY (explicitly PREDICTED, never live)
        try {
            PredictionDTO forecast = aiServiceClient.getPrediction(1);
            if (forecast.getDataPoints() != null && !forecast.getDataPoints().isEmpty()
                    && forecast.getDataPoints().get(0).getPredictedIntensity() != null) {
                PredictionDTO.DataPoint dp = forecast.getDataPoints().get(0);
                double intensity = dp.getPredictedIntensity();
                double emissions = round4(carbonCalculator.calculateCarbonFootprint(consumptionKwh, intensity));
                return CarbonEmissionDTO.CalculationEntry.builder()
                    .consumptionId(consumptionId)
                    .entryType(entryType)
                    .periodStart(periodStart != null ? periodStart.toString() : null)
                    .periodEnd(periodEnd != null ? periodEnd.toString() : null)
                    .consumptionKwh(round4(consumptionKwh))
                    .carbonIntensityGco2ePerKwh(round2(intensity))
                    .emissionKgCo2e(emissions)
                    .formula(CarbonCalculator.FORMULA)
                    .classification("PREDICTED")
                    .gridRegion(effectiveRegion)
                    .intensitySource("AI_RF_FORECAST_PROXY")
                    .intensityTimestamp(forecast.getReferenceTimestamp())
                    .matchedExactTimestamp(false)
                    .isLive(false)
                    .limitation("No recorded grid reading matched this period. Uses All-India National Grid RF forecast proxy seeded from historical data (not a Tamil Nadu-only live measurement).")
                    .build();
            }
        } catch (AiServiceUnavailableException ex) {
            log.debug("AI service unavailable during carbon calculation: {}", ex.getMessage());
        }

        // 4. Honest unavailable result
        return CarbonEmissionDTO.CalculationEntry.builder()
            .consumptionId(consumptionId)
            .entryType(entryType)
            .periodStart(periodStart != null ? periodStart.toString() : null)
            .periodEnd(periodEnd != null ? periodEnd.toString() : null)
            .consumptionKwh(round4(consumptionKwh))
            .carbonIntensityGco2ePerKwh(null)
            .emissionKgCo2e(null)
            .formula(CarbonCalculator.FORMULA)
            .classification("UNAVAILABLE")
            .gridRegion(effectiveRegion)
            .intensitySource("NONE")
            .intensityTimestamp(null)
            .matchedExactTimestamp(false)
            .isLive(false)
            .limitation("No recorded grid carbon-intensity reading or AI forecast is currently available for this region.")
            .build();
    }

    public CarbonEmissionDTO.HouseholdSummary summarizeHousehold(
            Household household,
            List<ElectricityConsumption> consumptions) {
        List<CarbonEmissionDTO.CalculationEntry> entries = new ArrayList<>();
        double totalKwh = 0.0;
        double calculatedKwh = 0.0;
        double measuredKg = 0.0;
        double estimatedKg = 0.0;
        double predictedKg = 0.0;
        int unavailableCount = 0;
        boolean anyLive = false;

        // Avoid hitting Flask repeatedly inside one summary when no DB rows exist by caching one proxy lookup per summary
        PredictionDTO cachedForecast = null;
        boolean forecastAttempted = false;
        boolean forecastUnavailable = false;

        for (ElectricityConsumption c : consumptions) {
            totalKwh += c.getConsumptionKwh();
            CarbonEmissionDTO.CalculationEntry calc;
            if (!forecastAttempted && gridRegionResolver.isSupported(household.getGridRegion())) {
                calc = calculateForConsumption(c, household.getGridRegion());
                if ("AI_RF_FORECAST_PROXY".equals(calc.getIntensitySource())) {
                    // Cache result metadata for subsequent unmatched entries inside this summary
                    forecastAttempted = true;
                    cachedForecast = PredictionDTO.builder()
                        .referenceTimestamp(calc.getIntensityTimestamp())
                        .dataPoints(List.of(PredictionDTO.DataPoint.builder()
                            .predictedIntensity(calc.getCarbonIntensityGco2ePerKwh())
                            .build()))
                        .build();
                } else if ("UNAVAILABLE".equals(calc.getClassification())) {
                    // Avoid retrying an unavailable AI service for every remaining row in this summary
                    forecastAttempted = true;
                    forecastUnavailable = true;
                }
            } else if (forecastUnavailable) {
                calc = calculateForConsumptionWithUnavailableForecast(c, household.getGridRegion());
            } else {
                calc = calculateForConsumptionWithSharedForecast(c, household.getGridRegion(), cachedForecast);
            }
            entries.add(calc);
            if (calc.getEmissionKgCo2e() != null) {
                calculatedKwh += c.getConsumptionKwh();
                switch (calc.getClassification()) {
                    case "MEASURED" -> measuredKg += calc.getEmissionKgCo2e();
                    case "ESTIMATED" -> estimatedKg += calc.getEmissionKgCo2e();
                    case "PREDICTED" -> predictedKg += calc.getEmissionKgCo2e();
                    default -> {}
                }
            } else {
                unavailableCount++;
            }
            if (Boolean.TRUE.equals(calc.getIsLive())) {
                anyLive = true;
            }
        }

        double totalEmission = measuredKg + estimatedKg + predictedKg;
        String limitation;
        if (consumptions.isEmpty()) {
            limitation = "No electricity consumption entries recorded for this household yet.";
        } else if (unavailableCount == consumptions.size()) {
            limitation = "Grid carbon intensity data is unavailable for this household's region.";
        } else if (predictedKg > 0 && measuredKg == 0 && estimatedKg == 0) {
            limitation = "Emissions are PREDICTED using the All-India National Grid RF forecast proxy (not live telemetry).";
        } else if (estimatedKg > 0 || predictedKg > 0 || unavailableCount > 0) {
            limitation = "Summary mixes available classifications; inspect per-entry badges (MEASURED / ESTIMATED / PREDICTED / UNAVAILABLE).";
        } else {
            limitation = "All entries matched recorded grid intensity readings within their consumption periods.";
        }

        return CarbonEmissionDTO.HouseholdSummary.builder()
            .householdId(household.getId())
            .householdName(household.getName())
            .gridRegion(household.getGridRegion())
            .gridRegionSupported(gridRegionResolver.isSupported(household.getGridRegion()))
            .gridRegionNote(gridRegionResolver.getNote(household.getGridRegion()))
            .totalConsumptionKwh(round4(totalKwh))
            .calculatedConsumptionKwh(round4(calculatedKwh))
            .totalEmissionKgCo2e(round4(totalEmission))
            .measuredEmissionKgCo2e(round4(measuredKg))
            .estimatedEmissionKgCo2e(round4(estimatedKg))
            .predictedEmissionKgCo2e(round4(predictedKg))
            .entryCount(consumptions.size())
            .unavailableCount(unavailableCount)
            .formula(CarbonCalculator.FORMULA)
            .isLive(anyLive)
            .limitation(limitation)
            .entries(entries)
            .build();
    }

    private CarbonEmissionDTO.CalculationEntry calculateForConsumptionWithUnavailableForecast(
            ElectricityConsumption entry,
            String gridRegion) {
        if (gridRegionResolver.isSupported(gridRegion)) {
            if (entry.getPeriodStart() != null && entry.getPeriodEnd() != null) {
                List<CarbonIntensity> windowRows = filterByRegion(
                    carbonIntensityRepository.findByTimestampBetween(entry.getPeriodStart(), entry.getPeriodEnd()),
                    gridRegion
                );
                if (!windowRows.isEmpty()) {
                    return calculateForConsumption(entry, gridRegion);
                }
            }
            List<CarbonIntensity> regionalRows = filterByRegion(
                carbonIntensityRepository.findByRegion(gridRegion),
                gridRegion
            );
            if (!regionalRows.isEmpty() || carbonIntensityRepository.findTopByOrderByTimestampDesc().isPresent()) {
                return calculateForConsumption(entry, gridRegion);
            }
        }
        return CarbonEmissionDTO.CalculationEntry.builder()
            .consumptionId(entry.getId())
            .entryType(entry.getEntryType())
            .periodStart(entry.getPeriodStart() != null ? entry.getPeriodStart().toString() : null)
            .periodEnd(entry.getPeriodEnd() != null ? entry.getPeriodEnd().toString() : null)
            .consumptionKwh(round4(entry.getConsumptionKwh()))
            .carbonIntensityGco2ePerKwh(null)
            .emissionKgCo2e(null)
            .formula(CarbonCalculator.FORMULA)
            .classification("UNAVAILABLE")
            .gridRegion(gridRegion)
            .intensitySource("NONE")
            .intensityTimestamp(null)
            .matchedExactTimestamp(false)
            .isLive(false)
            .limitation("No recorded grid carbon-intensity reading or AI forecast is currently available for this region.")
            .build();
    }

    private CarbonEmissionDTO.CalculationEntry calculateForConsumptionWithSharedForecast(
            ElectricityConsumption entry,
            String gridRegion,
            PredictionDTO cachedForecast) {
        if (cachedForecast == null || cachedForecast.getDataPoints() == null || cachedForecast.getDataPoints().isEmpty()) {
            return calculateForConsumption(entry, gridRegion);
        }
        // Check DB first (exact/nearest); only reuse cached forecast when DB has no reading
        if (gridRegionResolver.isSupported(gridRegion)) {
            List<CarbonIntensity> windowRows = (entry.getPeriodStart() != null && entry.getPeriodEnd() != null)
                ? filterByRegion(
                    carbonIntensityRepository.findByTimestampBetween(entry.getPeriodStart(), entry.getPeriodEnd()),
                    gridRegion
                )
                : List.of();
            List<CarbonIntensity> regionalRows = filterByRegion(
                carbonIntensityRepository.findByRegion(gridRegion),
                gridRegion
            );
            if (windowRows.isEmpty() && regionalRows.isEmpty()
                    && carbonIntensityRepository.findTopByOrderByTimestampDesc().isEmpty()) {
                double intensity = cachedForecast.getDataPoints().get(0).getPredictedIntensity();
                double emissions = round4(carbonCalculator.calculateCarbonFootprint(entry.getConsumptionKwh(), intensity));
                return CarbonEmissionDTO.CalculationEntry.builder()
                    .consumptionId(entry.getId())
                    .entryType(entry.getEntryType())
                    .periodStart(entry.getPeriodStart() != null ? entry.getPeriodStart().toString() : null)
                    .periodEnd(entry.getPeriodEnd() != null ? entry.getPeriodEnd().toString() : null)
                    .consumptionKwh(round4(entry.getConsumptionKwh()))
                    .carbonIntensityGco2ePerKwh(round2(intensity))
                    .emissionKgCo2e(emissions)
                    .formula(CarbonCalculator.FORMULA)
                    .classification("PREDICTED")
                    .gridRegion(gridRegion)
                    .intensitySource("AI_RF_FORECAST_PROXY")
                    .intensityTimestamp(cachedForecast.getReferenceTimestamp())
                    .matchedExactTimestamp(false)
                    .isLive(false)
                    .limitation("No recorded grid reading matched this period. Uses All-India National Grid RF forecast proxy seeded from historical data (not a Tamil Nadu-only live measurement).")
                    .build();
            }
        }
        return calculateForConsumption(entry, gridRegion);
    }

    private List<CarbonIntensity> filterByRegion(List<CarbonIntensity> rows, String region) {
        List<CarbonIntensity> matched = new ArrayList<>();
        for (CarbonIntensity row : rows) {
            if (row == null || row.getIntensity() == null) continue;
            if (row.getRegion() == null || row.getRegion().isBlank() || region.equalsIgnoreCase(row.getRegion())) {
                matched.add(row);
            }
        }
        return matched;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}

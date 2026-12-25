package com.carbonwise.utils;

import org.springframework.stereotype.Component;

@Component
public class CarbonCalculator {

    public static final String FORMULA =
        "Emissions (kgCO2e) = Consumption (kWh) * Carbon intensity (gCO2e/kWh) / 1000";

    public double calculateCarbonFootprint(double kWh, double carbonIntensity) {
        if (!Double.isFinite(kWh) || kWh < 0.0) {
            throw new IllegalArgumentException("Consumption (kWh) must be a finite non-negative number.");
        }
        if (!Double.isFinite(carbonIntensity) || carbonIntensity < 0.0) {
            throw new IllegalArgumentException("Carbon intensity (gCO2e/kWh) must be a finite non-negative number.");
        }
        return (kWh * carbonIntensity) / 1000.0;
    }

    public double calculateSavingsPercentage(double baseline, double optimized) {
        if (baseline == 0) return 0;
        return ((baseline - optimized) / baseline) * 100;
    }

    public String getCarbonStatus(double intensity) {
        if (intensity <= 150) return "CLEAN";
        else if (intensity <= 300) return "MODERATE";
        else if (intensity <= 450) return "DIRTY";
        else return "CRITICAL";
    }
}

package com.carbonwise.controller;

import com.carbonwise.dto.CarbonEmissionDTO;
import com.carbonwise.entity.Household;
import com.carbonwise.service.CarbonCalculationService;
import com.carbonwise.service.HouseholdService;
import com.carbonwise.utils.GridRegionResolver;
import com.carbonwise.validation.ElectricityValidation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/carbon")
@RequiredArgsConstructor
public class CarbonCalculatorController {

    private final CarbonCalculationService carbonCalculationService;
    private final HouseholdService householdService;
    private final ElectricityValidation electricityValidation;
    private final GridRegionResolver gridRegionResolver;

    @PostMapping("/calculate")
    public ResponseEntity<CarbonEmissionDTO.CalculationEntry> calculate(
            @RequestBody CarbonEmissionDTO.CalculationRequest request,
            Authentication authentication) {
        if (request == null || request.getConsumptionKwh() == null
                || !Double.isFinite(request.getConsumptionKwh()) || request.getConsumptionKwh() < 0.0) {
            throw new IllegalArgumentException("consumptionKwh must be a finite non-negative number");
        }
        String region = request.getRegion();
        if (request.getHouseholdId() != null && !request.getHouseholdId().isBlank()) {
            Household household = householdService.getOwnedEntity(request.getHouseholdId(), authentication);
            region = household.getGridRegion();
        }
        LocalDateTime start = (request.getPeriodStart() != null && !request.getPeriodStart().isBlank())
            ? electricityValidation.parseTimestamp(request.getPeriodStart(), "periodStart")
            : null;
        LocalDateTime end = (request.getPeriodEnd() != null && !request.getPeriodEnd().isBlank())
            ? electricityValidation.parseTimestamp(request.getPeriodEnd(), "periodEnd")
            : null;
        if (start != null && end != null && !end.isAfter(start)) {
            throw new IllegalArgumentException("periodEnd must be after periodStart");
        }

        CarbonEmissionDTO.CalculationEntry result = carbonCalculationService.calculateForPeriod(
            null,
            null,
            request.getConsumptionKwh(),
            start,
            end,
            region,
            request.getCarbonIntensityGco2ePerKwh()
        );
        return ResponseEntity.ok(result);
    }

    @GetMapping("/regions")
    public ResponseEntity<List<CarbonEmissionDTO.GridRegionInfo>> listRegions() {
        return ResponseEntity.ok(gridRegionResolver.listRegions());
    }
}

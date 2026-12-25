package com.carbonwise.controller;

import com.carbonwise.dto.CarbonEmissionDTO;
import com.carbonwise.dto.ElectricityConsumptionDTO;
import com.carbonwise.dto.HouseholdDTO;
import com.carbonwise.service.ElectricityConsumptionService;
import com.carbonwise.service.HouseholdService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/households")
@RequiredArgsConstructor
public class HouseholdController {

    private final HouseholdService householdService;
    private final ElectricityConsumptionService consumptionService;

    @PostMapping
    public ResponseEntity<HouseholdDTO> createHousehold(
            @RequestBody HouseholdDTO request,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(householdService.create(request, authentication));
    }

    @GetMapping
    public ResponseEntity<List<HouseholdDTO>> listHouseholds(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        return ResponseEntity.ok(householdService.list(userId, authentication));
    }

    @GetMapping("/{id}")
    public ResponseEntity<HouseholdDTO> getHousehold(
            @PathVariable String id,
            Authentication authentication) {
        return ResponseEntity.ok(householdService.getById(id, authentication));
    }

    @PutMapping("/{id}")
    public ResponseEntity<HouseholdDTO> updateHousehold(
            @PathVariable String id,
            @RequestBody HouseholdDTO request,
            Authentication authentication) {
        return ResponseEntity.ok(householdService.update(id, request, authentication));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteHousehold(
            @PathVariable String id,
            Authentication authentication) {
        householdService.delete(id, authentication);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/electricity")
    public ResponseEntity<ElectricityConsumptionDTO> addElectricityReading(
            @PathVariable String id,
            @RequestBody ElectricityConsumptionDTO request,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(consumptionService.addEntry(id, request, authentication));
    }

    @GetMapping("/{id}/electricity")
    public ResponseEntity<List<ElectricityConsumptionDTO>> listElectricityReadings(
            @PathVariable String id,
            @RequestParam(required = false) String entryType,
            Authentication authentication) {
        return ResponseEntity.ok(consumptionService.listEntries(id, entryType, authentication));
    }

    @DeleteMapping("/{id}/electricity/{entryId}")
    public ResponseEntity<Void> deleteElectricityReading(
            @PathVariable String id,
            @PathVariable String entryId,
            Authentication authentication) {
        consumptionService.deleteEntry(id, entryId, authentication);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/emissions")
    public ResponseEntity<CarbonEmissionDTO.HouseholdSummary> getHouseholdEmissions(
            @PathVariable String id,
            Authentication authentication) {
        return ResponseEntity.ok(consumptionService.getEmissionSummary(id, authentication));
    }
}

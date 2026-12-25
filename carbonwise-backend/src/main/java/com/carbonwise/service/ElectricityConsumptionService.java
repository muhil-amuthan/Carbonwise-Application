package com.carbonwise.service;

import com.carbonwise.dto.CarbonEmissionDTO;
import com.carbonwise.dto.ElectricityConsumptionDTO;
import com.carbonwise.entity.ElectricityConsumption;
import com.carbonwise.entity.Household;
import com.carbonwise.exception.DuplicateReadingException;
import com.carbonwise.exception.ResourceNotFoundException;
import com.carbonwise.repository.ElectricityConsumptionRepository;
import com.carbonwise.validation.ElectricityValidation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ElectricityConsumptionService {

    private final ElectricityConsumptionRepository consumptionRepository;
    private final HouseholdService householdService;
    private final ElectricityValidation electricityValidation;
    private final CarbonCalculationService carbonCalculationService;

    @Transactional
    public ElectricityConsumptionDTO addEntry(
            String householdId,
            ElectricityConsumptionDTO request,
            Authentication authentication) {
        Household household = householdService.getOwnedEntity(householdId, authentication);
        ElectricityValidation.ValidatedPeriod v = electricityValidation.validateAndResolve(request);

        boolean duplicate = consumptionRepository.existsByHouseholdIdAndEntryTypeAndPeriodStartAndPeriodEnd(
            household.getId(), v.entryType(), v.periodStart(), v.periodEnd()
        );
        if (duplicate) {
            throw new DuplicateReadingException(
                "A " + v.entryType() + " electricity reading already exists for this exact period."
            );
        }

        ElectricityConsumption entity = ElectricityConsumption.builder()
            .householdId(household.getId())
            .userId(household.getUserId())
            .entryType(v.entryType())
            .consumptionKwh(v.consumptionKwh())
            .meterReading(request.getMeterReading())
            .previousMeterReading(request.getPreviousMeterReading())
            .periodStart(v.periodStart())
            .periodEnd(v.periodEnd())
            .readingSource(v.readingSource())
            .meterId(request.getMeterId() != null && !request.getMeterId().isBlank() ? request.getMeterId().trim() : null)
            .notes(request.getNotes() != null && !request.getNotes().isBlank() ? request.getNotes().trim() : null)
            .createdAt(LocalDateTime.now())
            .build();

        ElectricityConsumption saved = consumptionRepository.save(entity);
        return toDTO(saved, household.getGridRegion());
    }

    public List<ElectricityConsumptionDTO> listEntries(
            String householdId,
            String entryType,
            Authentication authentication) {
        Household household = householdService.getOwnedEntity(householdId, authentication);
        List<ElectricityConsumption> rows;
        if (entryType != null && !entryType.isBlank()) {
            String normalized = entryType.trim().toUpperCase();
            if (!ElectricityValidation.VALID_ENTRY_TYPES.contains(normalized)) {
                throw new IllegalArgumentException("Invalid entryType. Allowed values: DAILY, MONTHLY");
            }
            rows = consumptionRepository.findByHouseholdIdAndEntryTypeOrderByPeriodStartDesc(household.getId(), normalized);
        } else {
            rows = consumptionRepository.findByHouseholdIdOrderByPeriodStartDesc(household.getId());
        }
        return rows.stream()
            .map(row -> toDTO(row, household.getGridRegion()))
            .collect(Collectors.toList());
    }

    public CarbonEmissionDTO.HouseholdSummary getEmissionSummary(
            String householdId,
            Authentication authentication) {
        Household household = householdService.getOwnedEntity(householdId, authentication);
        List<ElectricityConsumption> rows = consumptionRepository.findByHouseholdIdOrderByPeriodStartDesc(household.getId());
        return carbonCalculationService.summarizeHousehold(household, rows);
    }

    @Transactional
    public void deleteEntry(String householdId, String entryId, Authentication authentication) {
        Household household = householdService.getOwnedEntity(householdId, authentication);
        ElectricityConsumption entry = consumptionRepository.findById(entryId)
            .orElseThrow(() -> new ResourceNotFoundException("Electricity reading not found"));
        if (!household.getId().equals(entry.getHouseholdId())) {
            throw new ResourceNotFoundException("Electricity reading does not belong to this household");
        }
        consumptionRepository.deleteById(entry.getId());
    }

    private ElectricityConsumptionDTO toDTO(ElectricityConsumption entity, String gridRegion) {
        return ElectricityConsumptionDTO.builder()
            .id(entity.getId())
            .householdId(entity.getHouseholdId())
            .userId(entity.getUserId())
            .entryType(entity.getEntryType())
            .consumptionKwh(entity.getConsumptionKwh())
            .meterReading(entity.getMeterReading())
            .previousMeterReading(entity.getPreviousMeterReading())
            .periodStart(entity.getPeriodStart() != null ? entity.getPeriodStart().toString() : null)
            .periodEnd(entity.getPeriodEnd() != null ? entity.getPeriodEnd().toString() : null)
            .readingSource(entity.getReadingSource())
            .meterId(entity.getMeterId())
            .notes(entity.getNotes())
            .createdAt(entity.getCreatedAt() != null ? entity.getCreatedAt().toString() : null)
            .emission(carbonCalculationService.calculateForConsumption(entity, gridRegion))
            .build();
    }
}

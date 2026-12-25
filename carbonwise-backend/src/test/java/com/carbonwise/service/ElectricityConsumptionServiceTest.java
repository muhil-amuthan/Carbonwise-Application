package com.carbonwise.service;

import com.carbonwise.dto.CarbonEmissionDTO;
import com.carbonwise.dto.ElectricityConsumptionDTO;
import com.carbonwise.entity.ElectricityConsumption;
import com.carbonwise.entity.Household;
import com.carbonwise.exception.DuplicateReadingException;
import com.carbonwise.repository.ElectricityConsumptionRepository;
import com.carbonwise.validation.ElectricityValidation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ElectricityConsumptionServiceTest {

    @Mock
    private ElectricityConsumptionRepository consumptionRepository;

    @Mock
    private HouseholdService householdService;

    @Mock
    private CarbonCalculationService carbonCalculationService;

    private UsernamePasswordAuthenticationToken userAuth() {
        return new UsernamePasswordAuthenticationToken(
            "u-1", null, List.of(new SimpleGrantedAuthority("ROLE_CONSUMER"))
        );
    }

    @Test
    void derivesConsumptionFromMeterReadingsWhenKwhOmitted() {
        ElectricityConsumptionService svc = new ElectricityConsumptionService(
            consumptionRepository, householdService, new ElectricityValidation(), carbonCalculationService
        );
        Household hh = Household.builder().id("hh-1").userId("u-1").name("Home").gridRegion("IN_NATIONAL_GRID_PROXY").build();
        when(householdService.getOwnedEntity("hh-1", userAuth())).thenReturn(hh);
        when(consumptionRepository.existsByHouseholdIdAndEntryTypeAndPeriodStartAndPeriodEnd(any(), any(), any(), any())).thenReturn(false);
        when(consumptionRepository.save(any(ElectricityConsumption.class))).thenAnswer(inv -> {
            ElectricityConsumption e = inv.getArgument(0);
            e.setId("ec-1");
            return e;
        });
        when(carbonCalculationService.calculateForConsumption(any(), any())).thenReturn(
            CarbonEmissionDTO.CalculationEntry.builder().classification("UNAVAILABLE").build()
        );

        ElectricityConsumptionDTO out = svc.addEntry("hh-1", ElectricityConsumptionDTO.builder()
            .entryType("MONTHLY")
            .previousMeterReading(1200.0)
            .meterReading(1450.5)
            .periodStart("2026-11-01T00:00:00")
            .periodEnd("2026-12-01T00:00:00")
            .readingSource("MANUAL")
            .build(), userAuth());

        assertEquals(250.5, out.getConsumptionKwh());
        assertEquals("ec-1", out.getId());
    }

    @Test
    void rejectsDuplicatePeriodWithConflictException() {
        ElectricityConsumptionService svc = new ElectricityConsumptionService(
            consumptionRepository, householdService, new ElectricityValidation(), carbonCalculationService
        );
        Household hh = Household.builder().id("hh-1").userId("u-1").name("Home").gridRegion("IN_NATIONAL_GRID_PROXY").build();
        when(householdService.getOwnedEntity("hh-1", userAuth())).thenReturn(hh);
        when(consumptionRepository.existsByHouseholdIdAndEntryTypeAndPeriodStartAndPeriodEnd(any(), any(), any(), any())).thenReturn(true);

        assertThrows(DuplicateReadingException.class, () -> svc.addEntry("hh-1", ElectricityConsumptionDTO.builder()
            .entryType("DAILY")
            .consumptionKwh(12.5)
            .periodStart("2026-12-20T00:00:00")
            .periodEnd("2026-12-21T00:00:00")
            .build(), userAuth()));
        verify(consumptionRepository, never()).save(any());
    }

    @Test
    void rejectsInvalidMeterOrderNegativeKwhAndBadPeriod() {
        ElectricityValidation v = new ElectricityValidation();
        assertThrows(IllegalArgumentException.class, () -> v.validateAndResolve(ElectricityConsumptionDTO.builder()
            .entryType("DAILY")
            .previousMeterReading(500.0)
            .meterReading(450.0)
            .periodStart("2026-12-20T00:00:00")
            .periodEnd("2026-12-21T00:00:00")
            .build()));

        assertThrows(IllegalArgumentException.class, () -> v.validateAndResolve(ElectricityConsumptionDTO.builder()
            .entryType("DAILY")
            .consumptionKwh(-5.0)
            .periodStart("2026-12-20T00:00:00")
            .periodEnd("2026-12-21T00:00:00")
            .build()));

        assertThrows(IllegalArgumentException.class, () -> v.validateAndResolve(ElectricityConsumptionDTO.builder()
            .entryType("DAILY")
            .consumptionKwh(10.0)
            .periodStart("2026-12-21T00:00:00")
            .periodEnd("2026-12-20T00:00:00")
            .build()));
    }
}

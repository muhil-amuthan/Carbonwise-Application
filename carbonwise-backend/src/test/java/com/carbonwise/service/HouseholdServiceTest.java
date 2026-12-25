package com.carbonwise.service;

import com.carbonwise.dto.HouseholdDTO;
import com.carbonwise.entity.Household;
import com.carbonwise.repository.ElectricityConsumptionRepository;
import com.carbonwise.repository.HouseholdRepository;
import com.carbonwise.utils.GridRegionResolver;
import com.carbonwise.validation.HouseholdValidation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HouseholdServiceTest {

    @Mock
    private HouseholdRepository householdRepository;

    @Mock
    private ElectricityConsumptionRepository electricityConsumptionRepository;

    private HouseholdService service() {
        return new HouseholdService(
            householdRepository,
            electricityConsumptionRepository,
            new HouseholdValidation(),
            new GridRegionResolver()
        );
    }

    private UsernamePasswordAuthenticationToken userAuth(String userId) {
        return new UsernamePasswordAuthenticationToken(
            userId, null, List.of(new SimpleGrantedAuthority("ROLE_CONSUMER"))
        );
    }

    @Test
    void createResolvesIndiaGridRegionAndSetsFirstHouseholdPrimary() {
        HouseholdService svc = service();
        when(householdRepository.countByUserId("u-1")).thenReturn(0L);
        when(householdRepository.findByUserIdOrderByIsPrimaryDescCreatedAtDesc("u-1")).thenReturn(List.of());
        when(householdRepository.save(any(Household.class))).thenAnswer(inv -> {
            Household h = inv.getArgument(0);
            h.setId("hh-1");
            return h;
        });

        HouseholdDTO created = svc.create(HouseholdDTO.builder()
            .name("Chennai Home")
            .latitude(13.0827)
            .longitude(80.2707)
            .address("T. Nagar, Chennai")
            .locationSource("MAP_PIN")
            .country("India")
            .build(), userAuth("u-1"));

        assertEquals("hh-1", created.getId());
        assertEquals("IN_NATIONAL_GRID_PROXY", created.getGridRegion());
        assertTrue(Boolean.TRUE.equals(created.getGridRegionSupported()));
        assertTrue(Boolean.TRUE.equals(created.getIsPrimary()));
    }

    @Test
    void createMarksNonIndiaCoordinatesUnsupported() {
        HouseholdService svc = service();
        when(householdRepository.countByUserId("u-1")).thenReturn(1L);
        when(householdRepository.save(any(Household.class))).thenAnswer(inv -> inv.getArgument(0));

        HouseholdDTO created = svc.create(HouseholdDTO.builder()
            .name("Berlin Flat")
            .latitude(52.52)
            .longitude(13.405)
            .country("Germany")
            .build(), userAuth("u-1"));

        assertEquals("UNSUPPORTED", created.getGridRegion());
        assertFalse(Boolean.TRUE.equals(created.getGridRegionSupported()));
        assertFalse(Boolean.TRUE.equals(created.getIsPrimary()));
    }

    @Test
    void rejectsInvalidCoordinatesAndSingleAxisCoordinate() {
        HouseholdService svc = service();
        assertThrows(IllegalArgumentException.class, () -> svc.create(HouseholdDTO.builder()
            .name("Bad Pin")
            .latitude(13.08)
            .build(), userAuth("u-1")));

        assertThrows(IllegalArgumentException.class, () -> svc.create(HouseholdDTO.builder()
            .name("Bad Lat")
            .latitude(120.0)
            .longitude(80.0)
            .build(), userAuth("u-1")));
    }

    @Test
    void enforcesOwnershipIsolationOnGetUpdateAndDelete() {
        HouseholdService svc = service();
        Household foreign = Household.builder()
            .id("hh-foreign")
            .userId("owner-a")
            .name("Owner A Home")
            .gridRegion("IN_NATIONAL_GRID_PROXY")
            .build();
        when(householdRepository.findById("hh-foreign")).thenReturn(Optional.of(foreign));

        assertThrows(AccessDeniedException.class, () -> svc.getById("hh-foreign", userAuth("attacker-b")));
        assertThrows(AccessDeniedException.class, () -> svc.update("hh-foreign", HouseholdDTO.builder().name("Hacked").build(), userAuth("attacker-b")));
        assertThrows(AccessDeniedException.class, () -> svc.delete("hh-foreign", userAuth("attacker-b")));
        verify(householdRepository, never()).deleteById(any());
    }
}

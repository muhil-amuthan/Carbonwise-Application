package com.carbonwise.service;

import com.carbonwise.dto.HouseholdDTO;
import com.carbonwise.entity.Household;
import com.carbonwise.exception.ResourceNotFoundException;
import com.carbonwise.repository.ElectricityConsumptionRepository;
import com.carbonwise.repository.HouseholdRepository;
import com.carbonwise.security.SecurityUtils;
import com.carbonwise.utils.GridRegionResolver;
import com.carbonwise.validation.HouseholdValidation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class HouseholdService {

    private final HouseholdRepository householdRepository;
    private final ElectricityConsumptionRepository electricityConsumptionRepository;
    private final HouseholdValidation householdValidation;
    private final GridRegionResolver gridRegionResolver;

    @Transactional
    public HouseholdDTO create(HouseholdDTO request, Authentication authentication) {
        String ownerId = SecurityUtils.resolveTargetUserId(authentication, request != null ? request.getUserId() : null);
        householdValidation.validateCreateOrUpdate(request, true);

        String country = (request.getCountry() == null || request.getCountry().isBlank())
            ? "India"
            : request.getCountry().trim();
        String locationSource = (request.getLocationSource() == null || request.getLocationSource().isBlank())
            ? (request.getLatitude() != null ? "MAP_PIN" : "MANUAL")
            : request.getLocationSource().trim().toUpperCase();
        String region = gridRegionResolver.resolveRegion(request.getLatitude(), request.getLongitude(), country);

        boolean makePrimary = Boolean.TRUE.equals(request.getIsPrimary()) || householdRepository.countByUserId(ownerId) == 0;
        if (makePrimary) {
            clearPrimaryFlag(ownerId, null);
        }

        Household entity = Household.builder()
            .userId(ownerId)
            .name(request.getName().trim())
            .address(trimOrNull(request.getAddress()))
            .city(trimOrNull(request.getCity()))
            .state(trimOrNull(request.getState()))
            .country(country)
            .latitude(request.getLatitude())
            .longitude(request.getLongitude())
            .gridRegion(region)
            .locationSource(locationSource)
            .meterNumber(trimOrNull(request.getMeterNumber()))
            .occupants(request.getOccupants())
            .areaSqm(request.getAreaSqm())
            .isPrimary(makePrimary)
            .createdAt(LocalDateTime.now())
            .build();

        return toDTO(householdRepository.save(entity));
    }

    public List<HouseholdDTO> list(String requestedUserId, Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, requestedUserId);
        return householdRepository.findByUserIdOrderByIsPrimaryDescCreatedAtDesc(targetUserId).stream()
            .map(this::toDTO)
            .collect(Collectors.toList());
    }

    public Household getOwnedEntity(String householdId, Authentication authentication) {
        Household entity = householdRepository.findById(householdId)
            .orElseThrow(() -> new ResourceNotFoundException("Household not found"));
        SecurityUtils.requireOwnershipOrAdmin(authentication, entity.getUserId());
        return entity;
    }

    public HouseholdDTO getById(String householdId, Authentication authentication) {
        return toDTO(getOwnedEntity(householdId, authentication));
    }

    @Transactional
    public HouseholdDTO update(String householdId, HouseholdDTO request, Authentication authentication) {
        Household entity = getOwnedEntity(householdId, authentication);
        householdValidation.validateCreateOrUpdate(request, false);

        if (request.getName() != null) {
            entity.setName(request.getName().trim());
        }
        if (request.getAddress() != null) {
            entity.setAddress(trimOrNull(request.getAddress()));
        }
        if (request.getCity() != null) {
            entity.setCity(trimOrNull(request.getCity()));
        }
        if (request.getState() != null) {
            entity.setState(trimOrNull(request.getState()));
        }
        if (request.getCountry() != null && !request.getCountry().isBlank()) {
            entity.setCountry(request.getCountry().trim());
        }
        if (request.getLatitude() != null && request.getLongitude() != null) {
            entity.setLatitude(request.getLatitude());
            entity.setLongitude(request.getLongitude());
        }
        if (request.getLocationSource() != null && !request.getLocationSource().isBlank()) {
            entity.setLocationSource(request.getLocationSource().trim().toUpperCase());
        }
        if (request.getMeterNumber() != null) {
            entity.setMeterNumber(trimOrNull(request.getMeterNumber()));
        }
        if (request.getOccupants() != null) {
            entity.setOccupants(request.getOccupants());
        }
        if (request.getAreaSqm() != null) {
            entity.setAreaSqm(request.getAreaSqm());
        }
        if (Boolean.TRUE.equals(request.getIsPrimary())) {
            clearPrimaryFlag(entity.getUserId(), entity.getId());
            entity.setIsPrimary(true);
        } else if (Boolean.FALSE.equals(request.getIsPrimary())) {
            entity.setIsPrimary(false);
        }

        entity.setGridRegion(gridRegionResolver.resolveRegion(
            entity.getLatitude(), entity.getLongitude(), entity.getCountry()
        ));
        entity.setUpdatedAt(LocalDateTime.now());
        return toDTO(householdRepository.save(entity));
    }

    @Transactional
    public void delete(String householdId, Authentication authentication) {
        Household entity = getOwnedEntity(householdId, authentication);
        electricityConsumptionRepository.deleteByHouseholdId(entity.getId());
        householdRepository.deleteById(entity.getId());
    }

    private void clearPrimaryFlag(String userId, String excludeId) {
        List<Household> existing = householdRepository.findByUserIdOrderByIsPrimaryDescCreatedAtDesc(userId);
        for (Household h : existing) {
            if (Boolean.TRUE.equals(h.getIsPrimary()) && (excludeId == null || !excludeId.equals(h.getId()))) {
                h.setIsPrimary(false);
                householdRepository.save(h);
            }
        }
    }

    private static String trimOrNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public HouseholdDTO toDTO(Household entity) {
        String region = entity.getGridRegion();
        return HouseholdDTO.builder()
            .id(entity.getId())
            .userId(entity.getUserId())
            .name(entity.getName())
            .address(entity.getAddress())
            .city(entity.getCity())
            .state(entity.getState())
            .country(entity.getCountry())
            .latitude(entity.getLatitude())
            .longitude(entity.getLongitude())
            .gridRegion(region)
            .gridRegionLabel(gridRegionResolver.getLabel(region))
            .gridRegionNote(gridRegionResolver.getNote(region))
            .gridRegionSupported(gridRegionResolver.isSupported(region))
            .locationSource(entity.getLocationSource())
            .meterNumber(entity.getMeterNumber())
            .occupants(entity.getOccupants())
            .areaSqm(entity.getAreaSqm())
            .isPrimary(Boolean.TRUE.equals(entity.getIsPrimary()))
            .createdAt(entity.getCreatedAt() != null ? entity.getCreatedAt().toString() : null)
            .updatedAt(entity.getUpdatedAt() != null ? entity.getUpdatedAt().toString() : null)
            .build();
    }
}

package com.carbonwise.validation;

import com.carbonwise.dto.HouseholdDTO;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class HouseholdValidation {

    private static final Set<String> VALID_LOCATION_SOURCES = Set.of(
        "MAP_PIN", "SEARCH", "GPS", "MANUAL"
    );

    public void validateCreateOrUpdate(HouseholdDTO dto, boolean requireName) {
        if (dto == null) {
            throw new IllegalArgumentException("Household payload is required");
        }
        if (requireName || dto.getName() != null) {
            if (dto.getName() == null || dto.getName().isBlank()) {
                throw new IllegalArgumentException("Household name is required");
            }
            if (dto.getName().trim().length() > 100) {
                throw new IllegalArgumentException("Household name must be 100 characters or fewer");
            }
        }
        if ((dto.getLatitude() == null) != (dto.getLongitude() == null)) {
            throw new IllegalArgumentException("Both latitude and longitude must be provided together");
        }
        if (dto.getLatitude() != null) {
            if (!Double.isFinite(dto.getLatitude()) || dto.getLatitude() < -90.0 || dto.getLatitude() > 90.0) {
                throw new IllegalArgumentException("latitude must be a finite number between -90 and 90");
            }
        }
        if (dto.getLongitude() != null) {
            if (!Double.isFinite(dto.getLongitude()) || dto.getLongitude() < -180.0 || dto.getLongitude() > 180.0) {
                throw new IllegalArgumentException("longitude must be a finite number between -180 and 180");
            }
        }
        if (dto.getLocationSource() != null && !dto.getLocationSource().isBlank()) {
            String src = dto.getLocationSource().trim().toUpperCase();
            if (!VALID_LOCATION_SOURCES.contains(src)) {
                throw new IllegalArgumentException("Invalid locationSource. Allowed values: " + VALID_LOCATION_SOURCES);
            }
        }
        if (dto.getOccupants() != null && dto.getOccupants() <= 0) {
            throw new IllegalArgumentException("occupants must be greater than 0");
        }
        if (dto.getAreaSqm() != null && (!Double.isFinite(dto.getAreaSqm()) || dto.getAreaSqm() <= 0.0)) {
            throw new IllegalArgumentException("areaSqm must be a positive finite number");
        }
    }
}

package com.carbonwise.validation;

import com.carbonwise.dto.DeviceDTO;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class DeviceValidation {

    private static final Set<String> VALID_TYPES = Set.of(
        "SMART_PLUG", "EV_CHARGER", "AIR_CONDITIONER", "WASHING_MACHINE", "WATER_HEATER"
    );

    public void validateDevice(DeviceDTO dto) {
        if (dto == null) throw new IllegalArgumentException("Device payload is required");
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw new IllegalArgumentException("Device name is required");
        }
        if (dto.getType() == null || dto.getType().isBlank()) {
            throw new IllegalArgumentException("Device type is required");
        }
        if (!VALID_TYPES.contains(dto.getType().trim().toUpperCase())) {
            throw new IllegalArgumentException("Invalid device type. Allowed values: " + VALID_TYPES);
        }
        if (dto.getPowerRating() == null || !Double.isFinite(dto.getPowerRating()) || dto.getPowerRating() <= 0) {
            throw new IllegalArgumentException("Power rating must be a positive finite number");
        }
    }
}

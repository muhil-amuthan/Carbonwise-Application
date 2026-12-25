package com.carbonwise.mapper;

import com.carbonwise.dto.DeviceDTO;
import com.carbonwise.entity.Device;
import org.springframework.stereotype.Component;

@Component
public class DeviceMapper {
    public DeviceDTO toDTO(Device entity) {
        if (entity == null) return null;
        return DeviceDTO.builder()
            .id(entity.getId())
            .userId(entity.getUserId())
            .name(entity.getName())
            .type(entity.getType())
            .powerRating(entity.getPowerRating())
            .isActive(entity.getIsActive())
            .isScheduled(entity.getIsScheduled())
            .scheduleId(entity.getScheduleId())
            .createdAt(entity.getCreatedAt() != null ? entity.getCreatedAt().toString() : null)
            .build();
    }
}

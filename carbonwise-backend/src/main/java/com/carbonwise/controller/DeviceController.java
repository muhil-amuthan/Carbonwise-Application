package com.carbonwise.controller;

import com.carbonwise.dto.DeviceDTO;
import com.carbonwise.entity.Device;
import com.carbonwise.exception.ResourceNotFoundException;
import com.carbonwise.mapper.DeviceMapper;
import com.carbonwise.repository.DeviceRepository;
import com.carbonwise.security.SecurityUtils;
import com.carbonwise.validation.DeviceValidation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/device")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceRepository deviceRepository;
    private final DeviceMapper deviceMapper;
    private final DeviceValidation deviceValidation;

    @PostMapping
    public ResponseEntity<DeviceDTO> addDevice(
            @RequestBody DeviceDTO request,
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String ownerId = SecurityUtils.resolveTargetUserId(authentication, userId);
        deviceValidation.validateDevice(request);
        Device device = Device.builder()
            .userId(ownerId)
            .name(request.getName().trim())
            .type(request.getType().trim().toUpperCase())
            .powerRating(request.getPowerRating())
            .isActive(Boolean.TRUE.equals(request.getIsActive()))
            .isScheduled(false)
            .build();
        return ResponseEntity.ok(deviceMapper.toDTO(deviceRepository.save(device)));
    }

    @GetMapping
    public ResponseEntity<List<DeviceDTO>> getDevices(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, userId);
        return ResponseEntity.ok(
            deviceRepository.findByUserId(targetUserId).stream()
                .map(deviceMapper::toDTO)
                .collect(Collectors.toList())
        );
    }

    @PutMapping("/{id}")
    public ResponseEntity<DeviceDTO> updateDevice(
            @PathVariable String id,
            @RequestBody DeviceDTO request,
            Authentication authentication) {
        Device device = deviceRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        SecurityUtils.requireOwnershipOrAdmin(authentication, device.getUserId());

        if (request.getName() != null) {
            if (request.getName().isBlank()) {
                throw new IllegalArgumentException("Device name cannot be blank");
            }
            device.setName(request.getName().trim());
        }
        if (request.getType() != null) {
            deviceValidation.validateDevice(DeviceDTO.builder()
                .name(device.getName())
                .type(request.getType())
                .powerRating(request.getPowerRating() != null ? request.getPowerRating() : device.getPowerRating())
                .build());
            device.setType(request.getType().trim().toUpperCase());
        }
        if (request.getPowerRating() != null) {
            if (!Double.isFinite(request.getPowerRating()) || request.getPowerRating() <= 0) {
                throw new IllegalArgumentException("Power rating must be a positive finite number");
            }
            device.setPowerRating(request.getPowerRating());
        }
        if (request.getIsActive() != null) {
            device.setIsActive(request.getIsActive());
        }
        return ResponseEntity.ok(deviceMapper.toDTO(deviceRepository.save(device)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDevice(@PathVariable String id, Authentication authentication) {
        Device device = deviceRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        SecurityUtils.requireOwnershipOrAdmin(authentication, device.getUserId());
        deviceRepository.deleteById(id);
        return ResponseEntity.ok().build();
    }
}

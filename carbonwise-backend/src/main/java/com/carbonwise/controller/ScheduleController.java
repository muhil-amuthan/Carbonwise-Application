package com.carbonwise.controller;

import com.carbonwise.dto.ScheduleDTO;
import com.carbonwise.entity.Device;
import com.carbonwise.entity.Schedule;
import com.carbonwise.exception.ResourceNotFoundException;
import com.carbonwise.repository.DeviceRepository;
import com.carbonwise.repository.ScheduleRepository;
import com.carbonwise.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/schedule")
@RequiredArgsConstructor
public class ScheduleController {

    private final ScheduleRepository scheduleRepository;
    private final DeviceRepository deviceRepository;

    @PostMapping
    public ResponseEntity<ScheduleDTO> createSchedule(
            @RequestBody ScheduleDTO request,
            Authentication authentication) {
        if (request == null || request.getDeviceId() == null || request.getDeviceId().isBlank()) {
            throw new IllegalArgumentException("deviceId is required");
        }
        if (request.getStartTime() == null || request.getEndTime() == null) {
            throw new IllegalArgumentException("startTime and endTime are required");
        }
        String ownerId = SecurityUtils.resolveTargetUserId(authentication, request.getUserId());

        Device device = deviceRepository.findById(request.getDeviceId())
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        SecurityUtils.requireOwnershipOrAdmin(authentication, device.getUserId());

        LocalDateTime start;
        LocalDateTime end;
        try {
            start = LocalDateTime.parse(request.getStartTime());
            end = LocalDateTime.parse(request.getEndTime());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("startTime and endTime must be valid ISO-8601 local date-time strings");
        }
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("endTime must be after startTime");
        }

        Schedule schedule = Schedule.builder()
            .deviceId(device.getId())
            .userId(ownerId)
            .startTime(start)
            .endTime(end)
            .isAiRecommended(Boolean.TRUE.equals(request.getIsAiRecommended()))
            .estimatedCarbonSaving(request.getEstimatedCarbonSaving())
            .status("PENDING")
            .createdAt(LocalDateTime.now())
            .build();
        Schedule saved = scheduleRepository.save(schedule);
        return ResponseEntity.ok(toDTO(saved));
    }

    @GetMapping
    public ResponseEntity<List<ScheduleDTO>> getSchedules(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, userId);
        return ResponseEntity.ok(
            scheduleRepository.findByUserId(targetUserId).stream()
                .map(this::toDTO)
                .collect(Collectors.toList())
        );
    }

    @PutMapping("/{id}")
    public ResponseEntity<ScheduleDTO> updateScheduleStatus(
            @PathVariable String id,
            @RequestBody ScheduleDTO request,
            Authentication authentication) {
        Schedule existing = scheduleRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Schedule not found"));
        SecurityUtils.requireOwnershipOrAdmin(authentication, existing.getUserId());

        if (request == null || request.getStatus() == null || request.getStatus().isBlank()) {
            throw new IllegalArgumentException("status is required");
        }
        String upper = request.getStatus().trim().toUpperCase();
        if (!java.util.Set.of("PENDING", "RUNNING", "COMPLETED", "CANCELLED").contains(upper)) {
            throw new IllegalArgumentException("Invalid status. Allowed: PENDING, RUNNING, COMPLETED, CANCELLED");
        }
        existing.setStatus(upper);
        existing.setUpdatedAt(LocalDateTime.now());
        return ResponseEntity.ok(toDTO(scheduleRepository.save(existing)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteSchedule(
            @PathVariable String id,
            Authentication authentication) {
        Schedule existing = scheduleRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Schedule not found"));
        SecurityUtils.requireOwnershipOrAdmin(authentication, existing.getUserId());
        scheduleRepository.delete(existing);
        return ResponseEntity.noContent().build();
    }

    private ScheduleDTO toDTO(Schedule s) {
        return ScheduleDTO.builder()
            .id(s.getId())
            .deviceId(s.getDeviceId())
            .userId(s.getUserId())
            .startTime(s.getStartTime() != null ? s.getStartTime().toString() : null)
            .endTime(s.getEndTime() != null ? s.getEndTime().toString() : null)
            .isAiRecommended(s.getIsAiRecommended())
            .estimatedCarbonSaving(s.getEstimatedCarbonSaving())
            .status(s.getStatus())
            .build();
    }
}

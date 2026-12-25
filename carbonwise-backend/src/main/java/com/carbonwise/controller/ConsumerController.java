package com.carbonwise.controller;

import com.carbonwise.dto.CarbonDTO;
import com.carbonwise.dto.DashboardDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.entity.CarbonIntensity;
import com.carbonwise.entity.Device;
import com.carbonwise.entity.Report;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.carbonwise.mapper.CarbonMapper;
import com.carbonwise.repository.CarbonIntensityRepository;
import com.carbonwise.repository.DeviceRepository;
import com.carbonwise.repository.ReportRepository;
import com.carbonwise.security.SecurityUtils;
import com.carbonwise.service.PredictionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/consumer")
@RequiredArgsConstructor
public class ConsumerController {

    private final CarbonIntensityRepository carbonIntensityRepository;
    private final DeviceRepository deviceRepository;
    private final ReportRepository reportRepository;
    private final CarbonMapper carbonMapper;
    private final PredictionService predictionService;

    @GetMapping("/dashboard")
    public ResponseEntity<DashboardDTO> getDashboard(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, userId);

        CarbonIntensity latest = carbonIntensityRepository.findTopByOrderByTimestampDesc().orElse(null);
        List<Device> userDevices = deviceRepository.findByUserId(targetUserId);
        int activeDevices = (int) userDevices.stream().filter(d -> Boolean.TRUE.equals(d.getIsActive())).count();
        Report latestMonthly = reportRepository.findByUserIdAndType(targetUserId, "MONTHLY").orElse(null);

        String bestChargingTime = null;
        String bestApplianceTime = null;
        String gridScope = null;
        Boolean isLive = Boolean.FALSE;
        String dataStatus = latest != null ? "DATABASE_RECORD" : "NO_LIVE_DATA";

        try {
            PredictionDTO forecast = predictionService.getPrediction(24);
            bestChargingTime = forecast.getBestChargingTime();
            bestApplianceTime = forecast.getBestApplianceTime();
            gridScope = forecast.getGridScope();
            isLive = Boolean.TRUE.equals(forecast.getIsLive());
            if (latest == null) {
                dataStatus = "FORECAST_HISTORICAL_PROXY";
            }
        } catch (AiServiceUnavailableException ex) {
            log.debug("AI forecast unavailable while building dashboard: {}", ex.getMessage());
        }

        Double renewablePct = null;
        if (latest != null && latest.getSolarWindPercent() != null && latest.getHydroPercent() != null) {
            renewablePct = Double.valueOf(latest.getSolarWindPercent() + latest.getHydroPercent());
        } else if (latestMonthly != null) {
            renewablePct = latestMonthly.getRenewablePercentage();
        }

        DashboardDTO dashboard = DashboardDTO.builder()
            .liveCarbon(carbonMapper.toDTO(latest))
            .totalCarbonSaved(latestMonthly != null ? latestMonthly.getTotalCarbonSaved() : null)
            .totalElectricityUsed(latestMonthly != null ? latestMonthly.getTotalElectricityUsed() : null)
            .renewablePercentage(renewablePct)
            .activeDevices(activeDevices)
            .bestChargingTime(bestChargingTime)
            .bestApplianceTime(bestApplianceTime)
            .isLive(isLive)
            .dataStatus(dataStatus)
            .gridScope(gridScope)
            .build();
        return ResponseEntity.ok(dashboard);
    }

    @GetMapping("/carbon/live")
    public ResponseEntity<?> getLiveCarbon() {
        CarbonIntensity latest = carbonIntensityRepository.findTopByOrderByTimestampDesc().orElse(null);
        if (latest == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "status", "unavailable",
                "isLive", false,
                "message", "No live grid carbon intensity readings are recorded in the database."
            ));
        }
        return ResponseEntity.ok(carbonMapper.toDTO(latest));
    }

    @GetMapping("/carbon/history")
    public ResponseEntity<List<CarbonDTO>> getCarbonHistory(@RequestParam(defaultValue = "30") int days) {
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("days must be between 1 and 365");
        }
        LocalDateTime start = LocalDateTime.now().minusDays(days);
        return ResponseEntity.ok(
            carbonIntensityRepository.findByTimestampBetween(start, LocalDateTime.now()).stream()
                .map(carbonMapper::toDTO)
                .collect(Collectors.toList())
        );
    }
}

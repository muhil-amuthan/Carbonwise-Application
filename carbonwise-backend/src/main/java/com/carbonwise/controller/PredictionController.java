package com.carbonwise.controller;

import com.carbonwise.dto.DeviceRecommendationDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.service.PredictionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/prediction")
@RequiredArgsConstructor
public class PredictionController {

    private final PredictionService predictionService;

    @GetMapping("/1h")
    public ResponseEntity<PredictionDTO> get1h() {
        return toPredictionResponse(predictionService.getPrediction(1));
    }

    @GetMapping("/6h")
    public ResponseEntity<PredictionDTO> get6h() {
        return toPredictionResponse(predictionService.getPrediction(6));
    }

    @GetMapping("/12h")
    public ResponseEntity<PredictionDTO> get12h() {
        return toPredictionResponse(predictionService.getPrediction(12));
    }

    @GetMapping("/24h")
    public ResponseEntity<PredictionDTO> get24h() {
        return toPredictionResponse(predictionService.getPrediction(24));
    }

    @GetMapping("/live")
    public ResponseEntity<Map<String, Object>> getLive() {
        Map<String, Object> status = predictionService.getLiveStatus();
        boolean isLive = Boolean.TRUE.equals(status.get("isLive"));
        return ResponseEntity.status(isLive ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(status);
    }

    @GetMapping("/recommendation")
    public ResponseEntity<DeviceRecommendationDTO> getRecommendation(
            @RequestParam(defaultValue = "general") String device,
            @RequestParam(defaultValue = "24") int hours) {
        DeviceRecommendationDTO dto = predictionService.getRecommendation(device, hours);
        boolean ok = dto != null && "ok".equalsIgnoreCase(dto.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(dto);
    }

    private static ResponseEntity<PredictionDTO> toPredictionResponse(PredictionDTO dto) {
        if (dto == null || "unavailable".equalsIgnoreCase(dto.getStatus())) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(dto);
        }
        return ResponseEntity.ok(dto);
    }
}

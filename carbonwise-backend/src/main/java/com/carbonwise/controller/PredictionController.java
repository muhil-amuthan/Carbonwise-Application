package com.carbonwise.controller;

import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.service.PredictionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/prediction")
@RequiredArgsConstructor
public class PredictionController {

    private final PredictionService predictionService;

    @GetMapping("/1h")
    public ResponseEntity<PredictionDTO> get1h() {
        return ResponseEntity.ok(predictionService.getPrediction(1));
    }

    @GetMapping("/6h")
    public ResponseEntity<PredictionDTO> get6h() {
        return ResponseEntity.ok(predictionService.getPrediction(6));
    }

    @GetMapping("/12h")
    public ResponseEntity<PredictionDTO> get12h() {
        return ResponseEntity.ok(predictionService.getPrediction(12));
    }

    @GetMapping("/24h")
    public ResponseEntity<PredictionDTO> get24h() {
        return ResponseEntity.ok(predictionService.getPrediction(24));
    }

    @GetMapping("/live")
    public ResponseEntity<Map<String, Object>> getLive() {
        Map<String, Object> status = predictionService.getLiveStatus();
        boolean isLive = Boolean.TRUE.equals(status.get("isLive"));
        return ResponseEntity.status(isLive ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(status);
    }

    @GetMapping("/recommendation")
    public ResponseEntity<Map<String, Object>> getRecommendation(
            @RequestParam(defaultValue = "general") String device,
            @RequestParam(defaultValue = "24") int hours) {
        Map<String, Object> rec = predictionService.getRecommendation(device, hours);
        boolean ok = "ok".equals(rec.get("status"));
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(rec);
    }
}

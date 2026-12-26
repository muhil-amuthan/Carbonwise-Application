package com.carbonwise.controller;

import com.carbonwise.ai.AiServiceClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final AiServiceClient aiServiceClient;

    @GetMapping("/")
    public ResponseEntity<Map<String, Object>> root() {
        return ResponseEntity.ok(Map.of("service", "CarbonWise API", "status", "running",
            "health", "/health", "frontend", "https://carbonwise-application.vercel.app"));
    }

    @GetMapping({"/health", "/api/health"})
    public ResponseEntity<Map<String, Object>> health() {
        boolean dbUp = checkDatabase();
        boolean aiUp = aiServiceClient.isHealthy();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", dbUp ? (aiUp ? "healthy" : "degraded") : "unhealthy");
        body.put("service", "carbonwise-backend");
        body.put("database", dbUp ? "up" : "down");
        body.put("aiService", aiUp ? "up" : "unavailable");

        HttpStatus status = dbUp ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(body);
    }

    private boolean checkDatabase() {
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return result != null && result == 1;
        } catch (Exception ex) {
            log.warn("Database health check failed: {}", ex.getMessage());
            return false;
        }
    }
}

package com.carbonwise.provider.controller;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.GridDataService;
import com.carbonwise.provider.util.ProviderRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@RestController
@RequestMapping("/api/grid")
@RequiredArgsConstructor
public class GridDataController {

    private final GridDataService gridDataService;
    private final ProviderRateLimiter rateLimiter;
    private final ProviderProperties properties;

    @GetMapping("/current")
    public ResponseEntity<?> getCurrent(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            HttpServletRequest request) {
        if (!rateLimiter.allow("grid:" + clientIp(request), properties.getRateLimitPerMinute())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", 429, "error", "Too Many Requests", "message", "Rate limit exceeded."));
        }
        ProviderDTO.GridObservation obs = gridDataService.getCurrent(region, lat, lng);
        boolean ok = !"unavailable".equalsIgnoreCase(obs.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(obs);
    }

    @GetMapping("/history")
    public ResponseEntity<?> getHistory(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String start,
            @RequestParam(required = false) String end,
            HttpServletRequest request) {
        if (!rateLimiter.allow("grid:" + clientIp(request), properties.getRateLimitPerMinute())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", 429, "error", "Too Many Requests", "message", "Rate limit exceeded."));
        }
        LocalDateTime startDt = parseOptionalUtc(start, "start");
        LocalDateTime endDt = parseOptionalUtc(end, "end");
        ProviderDTO.GridSeriesResponse resp = gridDataService.getHistory(region, startDt, endDt);
        boolean ok = !"unavailable".equalsIgnoreCase(resp.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(resp);
    }

    @GetMapping("/forecast")
    public ResponseEntity<?> getForecast(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(defaultValue = "24") int hours,
            HttpServletRequest request) {
        if (!rateLimiter.allow("grid:" + clientIp(request), properties.getRateLimitPerMinute())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", 429, "error", "Too Many Requests", "message", "Rate limit exceeded."));
        }
        ProviderDTO.GridSeriesResponse resp = gridDataService.getForecast(region, lat, lng, hours);
        boolean ok = !"unavailable".equalsIgnoreCase(resp.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(resp);
    }

    private static LocalDateTime parseOptionalUtc(String raw, String field) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDateTime.ofInstant(Instant.parse(raw.trim()), ZoneOffset.UTC);
        } catch (Exception ex) {
            try {
                return LocalDateTime.parse(raw.trim());
            } catch (Exception ex2) {
                throw new IllegalArgumentException(field + " must be an ISO-8601 timestamp");
            }
        }
    }

    private static String clientIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "unknown";
    }
}

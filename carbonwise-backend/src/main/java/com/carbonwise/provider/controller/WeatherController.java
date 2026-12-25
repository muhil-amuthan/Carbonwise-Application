package com.carbonwise.provider.controller;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.WeatherDataService;
import com.carbonwise.provider.util.ProviderRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/weather")
@RequiredArgsConstructor
public class WeatherController {

    private final WeatherDataService weatherDataService;
    private final ProviderRateLimiter rateLimiter;
    private final ProviderProperties properties;

    @GetMapping("/current")
    public ResponseEntity<?> getCurrent(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) String region,
            HttpServletRequest request) {
        if (!rateLimiter.allow("weather:" + clientIp(request), properties.getRateLimitPerMinute())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", 429, "error", "Too Many Requests", "message", "Rate limit exceeded."));
        }
        ProviderDTO.WeatherObservationDTO obs = weatherDataService.getCurrent(lat, lng, region);
        boolean ok = !"unavailable".equalsIgnoreCase(obs.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(obs);
    }

    @GetMapping("/forecast")
    public ResponseEntity<?> getForecast(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) String region,
            @RequestParam(defaultValue = "24") int hours,
            HttpServletRequest request) {
        if (!rateLimiter.allow("weather:" + clientIp(request), properties.getRateLimitPerMinute())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", 429, "error", "Too Many Requests", "message", "Rate limit exceeded."));
        }
        ProviderDTO.WeatherForecastResponse resp = weatherDataService.getForecast(lat, lng, region, hours);
        boolean ok = !"unavailable".equalsIgnoreCase(resp.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(resp);
    }

    private static String clientIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "unknown";
    }
}

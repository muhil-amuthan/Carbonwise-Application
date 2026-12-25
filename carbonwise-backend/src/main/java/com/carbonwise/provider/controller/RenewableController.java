package com.carbonwise.provider.controller;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.RenewableDataService;
import com.carbonwise.provider.util.ProviderRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/renewable")
@RequiredArgsConstructor
public class RenewableController {

    private final RenewableDataService renewableDataService;
    private final ProviderRateLimiter rateLimiter;
    private final ProviderProperties properties;

    @GetMapping("/current")
    public ResponseEntity<?> getCurrent(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            HttpServletRequest request) {
        if (!rateLimiter.allow("renewable:" + clientIp(request), properties.getRateLimitPerMinute())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", 429, "error", "Too Many Requests", "message", "Rate limit exceeded."));
        }
        ProviderDTO.RenewableSnapshotDTO snap = renewableDataService.getCurrent(region, lat, lng);
        boolean ok = !"unavailable".equalsIgnoreCase(snap.getStatus());
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(snap);
    }

    private static String clientIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "unknown";
    }
}

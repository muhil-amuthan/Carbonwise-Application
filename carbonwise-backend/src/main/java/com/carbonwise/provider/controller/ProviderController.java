package com.carbonwise.provider.controller;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.service.GridDataService;
import com.carbonwise.provider.service.ProviderRegistryService;
import com.carbonwise.provider.service.RenewableDataService;
import com.carbonwise.provider.service.WeatherDataService;
import com.carbonwise.provider.util.ProviderCache;
import com.carbonwise.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ProviderController {

    private final ProviderRegistryService registry;
    private final ProviderCache cache;
    private final GridDataService gridDataService;
    private final WeatherDataService weatherDataService;
    private final RenewableDataService renewableDataService;
    private final ProviderProperties properties;

    /** Public, secret-free provider health and availability summary. */
    @GetMapping("/api/providers/status")
    public ResponseEntity<List<ProviderDTO.ProviderStatusDTO>> getPublicStatus() {
        return ResponseEntity.ok(registry.listStatuses());
    }

    /** Admin-only config update (enable/disable, preferred provider, priority, refresh interval). */
    @PutMapping("/api/admin/providers/{providerKey}")
    public ResponseEntity<ProviderDTO.ProviderStatusDTO> updateProviderConfig(
            @PathVariable String providerKey,
            @RequestBody ProviderDTO.ProviderConfigUpdateRequest request,
            Authentication authentication) {
        String actor = SecurityUtils.requireAuthenticatedUserId(authentication);
        ProviderDTO.ProviderStatusDTO updated = registry.updateConfig(providerKey, request, actor);
        cache.invalidatePrefix("grid:");
        cache.invalidatePrefix("weather:");
        cache.invalidatePrefix("renewable:");
        return ResponseEntity.ok(updated);
    }

    /** Admin-only encrypted credential update. Secrets are never echoed or logged. */
    @PutMapping("/api/admin/providers/{providerKey}/credential")
    public ResponseEntity<Map<String, Object>> updateProviderCredential(
            @PathVariable String providerKey,
            @RequestBody ProviderDTO.ProviderCredentialRequest request,
            Authentication authentication) {
        String actor = SecurityUtils.requireAuthenticatedUserId(authentication);
        registry.updateCredential(providerKey, request, actor);
        cache.invalidatePrefix("grid:");
        cache.invalidatePrefix("weather:");
        cache.invalidatePrefix("renewable:");
        return ResponseEntity.ok(Map.of(
                "providerKey", providerKey,
                "credentialConfigured", true,
                "message", "Encrypted credential saved (secret redacted)."
        ));
    }

    @DeleteMapping("/api/admin/providers/{providerKey}/credential")
    public ResponseEntity<Void> clearProviderCredential(
            @PathVariable String providerKey,
            Authentication authentication) {
        String actor = SecurityUtils.requireAuthenticatedUserId(authentication);
        registry.clearCredential(providerKey, actor);
        cache.invalidatePrefix("grid:");
        cache.invalidatePrefix("weather:");
        cache.invalidatePrefix("renewable:");
        return ResponseEntity.noContent().build();
    }

    /** Admin-only manual synchronization trigger (bypasses cache). */
    @PostMapping("/api/admin/providers/{providerKey}/sync")
    public ResponseEntity<Map<String, Object>> triggerSync(
            @PathVariable String providerKey,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            Authentication authentication) {
        String actor = SecurityUtils.requireAuthenticatedUserId(authentication);
        String effRegion = region != null && !region.isBlank() ? region : properties.getDefaultRegion();
        double effLat = lat != null ? lat : properties.getDefaultLatitude();
        double effLng = lng != null ? lng : properties.getDefaultLongitude();

        registry.writeAudit(actor, providerKey, "MANUAL_SYNC", "region=" + effRegion);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("providerKey", providerKey);
        if (ProviderRegistryService.KEY_OPENWEATHERMAP.equalsIgnoreCase(providerKey)) {
            cache.invalidatePrefix("weather:");
            result.put("weather", weatherDataService.getCurrent(effLat, effLng, effRegion));
        } else {
            cache.invalidatePrefix("grid:");
            cache.invalidatePrefix("renewable:");
            result.put("grid", gridDataService.getCurrent(effRegion, effLat, effLng));
            result.put("renewable", renewableDataService.getCurrent(effRegion, effLat, effLng));
        }
        return ResponseEntity.ok(result);
    }

    @GetMapping("/api/admin/providers/audit")
    public ResponseEntity<List<ProviderDTO.ProviderAuditLogDTO>> listAuditLogs(
            @RequestParam(required = false) String providerKey) {
        return ResponseEntity.ok(registry.listAuditLogs(providerKey));
    }
}

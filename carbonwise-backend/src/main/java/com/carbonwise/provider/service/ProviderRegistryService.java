package com.carbonwise.provider.service;

import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.entity.ProviderAuditLog;
import com.carbonwise.provider.entity.ProviderConfig;
import com.carbonwise.provider.entity.ProviderHealth;
import com.carbonwise.provider.repository.ProviderAuditLogRepository;
import com.carbonwise.provider.repository.ProviderConfigRepository;
import com.carbonwise.provider.repository.ProviderHealthRepository;
import com.carbonwise.provider.security.CredentialEncryptor;
import com.carbonwise.provider.util.ProviderFetchException;
import com.carbonwise.provider.util.ProviderRetryExecutor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProviderRegistryService {

    public static final String KEY_ELECTRICITY_MAPS = "ELECTRICITY_MAPS";
    public static final String KEY_WATTTIME = "WATTTIME";
    public static final String KEY_INDIA_OFFICIAL = "INDIA_OFFICIAL_GRID";
    public static final String KEY_OPENWEATHERMAP = "OPENWEATHERMAP";

    private final ProviderProperties properties;
    private final ProviderConfigRepository configRepository;
    private final ProviderHealthRepository healthRepository;
    private final ProviderAuditLogRepository auditLogRepository;
    private final CredentialEncryptor encryptor;
    private final ObjectMapper objectMapper;

    public record ResolvedCredential(String apiKey, String username, String password, String source) {
        public boolean isPresent() {
            return (apiKey != null && !apiKey.isBlank())
                    || (username != null && !username.isBlank() && password != null && !password.isBlank());
        }

        @Override
        public String toString() {
            return "ResolvedCredential[source=" + source + ", present=" + isPresent() + "]";
        }
    }

    @PostConstruct
    public void ensureDefaults() {
        try {
            seedIfMissing(KEY_ELECTRICITY_MAPS, "GRID", "Electricity Maps v3",
                    properties.getElectricityMaps().isEnabled(), true, 10,
                    properties.getElectricityMaps().getBaseUrl(),
                    properties.getElectricityMaps().getSupportedZones(),
                    "ELECTRICITY_MAPS_API_KEY");
            seedIfMissing(KEY_INDIA_OFFICIAL, "GRID", "Official Indian Grid Feed (CEA / data.gov.in)",
                    properties.getIndiaOfficialGrid().isEnabled(), false, 20,
                    properties.getIndiaOfficialGrid().getBaseUrl(),
                    properties.getIndiaOfficialGrid().getSupportedRegions(),
                    "INDIA_GRID_API_URL / INDIA_GRID_API_KEY");
            seedIfMissing(KEY_WATTTIME, "GRID", "WattTime v3 MOER",
                    properties.getWatttime().isEnabled(), false, 30,
                    properties.getWatttime().getBaseUrl(),
                    properties.getWatttime().getSupportedRegions(),
                    "WATTTIME_USERNAME / WATTTIME_PASSWORD");
            seedIfMissing(KEY_OPENWEATHERMAP, "WEATHER", "OpenWeatherMap 2.5",
                    properties.getOpenweathermap().isEnabled(), true, 10,
                    properties.getOpenweathermap().getBaseUrl(),
                    "GLOBAL",
                    "OPENWEATHERMAP_API_KEY");
        } catch (Exception ex) {
            log.warn("Provider default seeding skipped: {}", ex.getMessage());
        }
    }

    private void seedIfMissing(
            String key,
            String category,
            String displayName,
            boolean enabled,
            boolean preferred,
            int priority,
            String baseUrl,
            String regions,
            String envKey) {
        if (!configRepository.existsById(key)) {
            configRepository.save(ProviderConfig.builder()
                    .providerKey(key)
                    .category(category)
                    .displayName(displayName)
                    .enabled(enabled)
                    .isPreferred(preferred)
                    .priority(priority)
                    .baseUrl(baseUrl)
                    .supportedRegions(regions)
                    .refreshIntervalSeconds(900)
                    .timeoutMs(properties.getReadTimeoutMs())
                    .credentialEnvKey(envKey)
                    .build());
        }
        if (!healthRepository.existsById(key)) {
            boolean hasCred = resolveCredential(key).isPresent();
            String initialStatus = !enabled ? "DISABLED" : (hasCred ? "DEGRADED" : "UNCONFIGURED");
            if (KEY_INDIA_OFFICIAL.equals(key) && enabled && (baseUrl == null || baseUrl.isBlank())) {
                initialStatus = "UNCONFIGURED";
            }
            healthRepository.save(ProviderHealth.builder()
                    .providerKey(key)
                    .status(initialStatus)
                    .consecutiveFailures(0)
                    .build());
        }
    }

    public ProviderConfig getConfigOrDefault(String key) {
        return configRepository.findById(key).orElseGet(() -> ProviderConfig.builder()
                .providerKey(key)
                .category(KEY_OPENWEATHERMAP.equals(key) ? "WEATHER" : "GRID")
                .displayName(key)
                .enabled(false)
                .isPreferred(false)
                .priority(100)
                .refreshIntervalSeconds(900)
                .timeoutMs(properties.getReadTimeoutMs())
                .build());
    }

    public boolean isEnabled(String key) {
        return Boolean.TRUE.equals(getConfigOrDefault(key).getEnabled());
    }

    public String getEffectiveBaseUrl(String key, String fallback) {
        ProviderConfig cfg = getConfigOrDefault(key);
        if (cfg.getBaseUrl() != null && !cfg.getBaseUrl().isBlank()) {
            return stripTrailingSlash(cfg.getBaseUrl());
        }
        return stripTrailingSlash(fallback);
    }

    public Set<String> getSupportedRegions(String key) {
        String raw = getConfigOrDefault(key).getSupportedRegions();
        if (raw == null || raw.isBlank()) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        for (String item : raw.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) out.add(trimmed.toUpperCase(Locale.ROOT));
        }
        return out;
    }

    public ResolvedCredential resolveCredential(String key) {
        // 1. Check encrypted DB override if configured by admin
        Optional<ProviderConfig> cfgOpt = configRepository.findById(key);
        if (cfgOpt.isPresent() && cfgOpt.get().getEncryptedCredential() != null
                && !cfgOpt.get().getEncryptedCredential().isBlank() && encryptor.isConfigured()) {
            try {
                String json = encryptor.decrypt(cfgOpt.get().getEncryptedCredential());
                if (json != null && !json.isBlank()) {
                    Map<String, String> parsed = objectMapper.readValue(
                            json, new TypeReference<Map<String, String>>() {});
                    ResolvedCredential dbCred = new ResolvedCredential(
                            parsed.get("apiKey"),
                            parsed.get("username"),
                            parsed.get("password"),
                            "ENCRYPTED_DB");
                    if (dbCred.isPresent()) return dbCred;
                }
            } catch (Exception ex) {
                log.warn("Could not decrypt stored credential for {}: {}", key, ex.getClass().getSimpleName());
            }
        }

        // 2. Fall back to server-side environment properties
        return switch (key) {
            case KEY_ELECTRICITY_MAPS -> new ResolvedCredential(
                    properties.getElectricityMaps().getApiKey(), null, null,
                    hasText(properties.getElectricityMaps().getApiKey()) ? "ENV_VAR" : "NONE");
            case KEY_WATTTIME -> {
                boolean present = hasText(properties.getWatttime().getUsername())
                        && hasText(properties.getWatttime().getPassword());
                yield new ResolvedCredential(
                        null,
                        properties.getWatttime().getUsername(),
                        properties.getWatttime().getPassword(),
                        present ? "ENV_VAR" : "NONE");
            }
            case KEY_INDIA_OFFICIAL -> new ResolvedCredential(
                    properties.getIndiaOfficialGrid().getApiKey(), null, null,
                    hasText(properties.getIndiaOfficialGrid().getApiKey()) ? "ENV_VAR" : "NONE");
            case KEY_OPENWEATHERMAP -> new ResolvedCredential(
                    properties.getOpenweathermap().getApiKey(), null, null,
                    hasText(properties.getOpenweathermap().getApiKey()) ? "ENV_VAR" : "NONE");
            default -> new ResolvedCredential(null, null, null, "NONE");
        };
    }

    public List<String> getOrderedProviderKeys(String category) {
        List<ProviderConfig> configs = configRepository.findByCategoryOrderByPriorityAsc(category);
        if (configs.isEmpty()) {
            return List.of(KEY_ELECTRICITY_MAPS, KEY_INDIA_OFFICIAL, KEY_WATTTIME);
        }
        return configs.stream()
                .sorted(Comparator
                        .comparing((ProviderConfig c) -> !Boolean.TRUE.equals(c.getIsPreferred()))
                        .thenComparing(c -> c.getPriority() != null ? c.getPriority() : 100))
                .map(ProviderConfig::getProviderKey)
                .toList();
    }

    @Transactional
    public void recordSuccess(String key, long latencyMs) {
        ProviderHealth health = healthRepository.findById(key)
                .orElse(ProviderHealth.builder().providerKey(key).build());
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        health.setStatus("HEALTHY");
        health.setLastAttemptAt(now);
        health.setLastSuccessAt(now);
        health.setLastErrorCode(null);
        health.setLastErrorMessage(null);
        health.setConsecutiveFailures(0);
        health.setLatencyMs(Math.max(0L, latencyMs));
        healthRepository.save(health);
    }

    @Transactional
    public void recordFailure(String key, ProviderFetchException ex, long latencyMs) {
        ProviderHealth health = healthRepository.findById(key)
                .orElse(ProviderHealth.builder().providerKey(key).build());
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        health.setStatus(ex.getHealthStatus() != null ? ex.getHealthStatus() : "ERROR");
        health.setLastAttemptAt(now);
        health.setLastErrorCode(ex.getHttpStatus());
        health.setLastErrorMessage(ProviderRetryExecutor.sanitize(ex.getMessage()));
        health.setConsecutiveFailures((health.getConsecutiveFailures() == null ? 0 : health.getConsecutiveFailures()) + 1);
        health.setLatencyMs(Math.max(0L, latencyMs));
        if (ex.getRateLimitRemaining() != null) {
            health.setRateLimitRemaining(ex.getRateLimitRemaining());
        }
        if (ex.getRateLimitResetAt() != null) {
            health.setRateLimitResetAt(LocalDateTime.ofInstant(ex.getRateLimitResetAt(), ZoneOffset.UTC));
        }
        healthRepository.save(health);

        String auditAction = "RATE_LIMITED".equals(ex.getHealthStatus()) ? "RATE_LIMITED" : "SYNC_FAILED";
        writeAudit(null, key, auditAction, ProviderRetryExecutor.sanitize(ex.getMessage()));
    }

    public List<ProviderDTO.ProviderStatusDTO> listStatuses() {
        List<ProviderConfig> configs = configRepository.findAllByOrderByCategoryAscPriorityAsc();
        List<ProviderDTO.ProviderStatusDTO> result = new ArrayList<>();
        for (ProviderConfig cfg : configs) {
            ProviderHealth h = healthRepository.findById(cfg.getProviderKey()).orElse(null);
            ResolvedCredential cred = resolveCredential(cfg.getProviderKey());
            boolean configured = cred.isPresent();
            if (KEY_INDIA_OFFICIAL.equals(cfg.getProviderKey())) {
                configured = cfg.getBaseUrl() != null && !cfg.getBaseUrl().isBlank();
            }
            String effectiveStatus;
            if (!Boolean.TRUE.equals(cfg.getEnabled())) {
                effectiveStatus = "DISABLED";
            } else if (!configured) {
                effectiveStatus = "UNCONFIGURED";
            } else if (h != null && h.getStatus() != null) {
                effectiveStatus = h.getStatus();
            } else {
                effectiveStatus = "DEGRADED";
            }

            List<String> regions = new ArrayList<>();
            if (cfg.getSupportedRegions() != null && !cfg.getSupportedRegions().isBlank()) {
                for (String r : cfg.getSupportedRegions().split(",")) {
                    if (!r.trim().isEmpty()) regions.add(r.trim());
                }
            }

            result.add(ProviderDTO.ProviderStatusDTO.builder()
                    .providerKey(cfg.getProviderKey())
                    .category(cfg.getCategory())
                    .displayName(cfg.getDisplayName())
                    .enabled(Boolean.TRUE.equals(cfg.getEnabled()))
                    .preferred(Boolean.TRUE.equals(cfg.getIsPreferred()))
                    .priority(cfg.getPriority())
                    .baseUrl(cfg.getBaseUrl())
                    .supportedRegions(regions)
                    .refreshIntervalSeconds(cfg.getRefreshIntervalSeconds())
                    .timeoutMs(cfg.getTimeoutMs())
                    .credentialEnvKey(cfg.getCredentialEnvKey())
                    .credentialConfigured(configured)
                    .credentialSource(cred.source())
                    .status(effectiveStatus)
                    .lastAttemptAt(h != null && h.getLastAttemptAt() != null ? h.getLastAttemptAt().toString() + "Z" : null)
                    .lastSuccessAt(h != null && h.getLastSuccessAt() != null ? h.getLastSuccessAt().toString() + "Z" : null)
                    .lastErrorCode(h != null ? h.getLastErrorCode() : null)
                    .lastErrorMessage(h != null ? h.getLastErrorMessage() : null)
                    .consecutiveFailures(h != null && h.getConsecutiveFailures() != null ? h.getConsecutiveFailures() : 0)
                    .latencyMs(h != null ? h.getLatencyMs() : null)
                    .rateLimitRemaining(h != null ? h.getRateLimitRemaining() : null)
                    .rateLimitResetAt(h != null && h.getRateLimitResetAt() != null ? h.getRateLimitResetAt().toString() + "Z" : null)
                    .build());
        }
        return result;
    }

    @Transactional
    public ProviderDTO.ProviderStatusDTO updateConfig(
            String key,
            ProviderDTO.ProviderConfigUpdateRequest req,
            String actorUserId) {
        ProviderConfig cfg = configRepository.findById(key)
                .orElseThrow(() -> new IllegalArgumentException("Unknown provider key: " + key));
        if (req.getEnabled() != null) {
            cfg.setEnabled(req.getEnabled());
        }
        if (req.getPriority() != null) {
            if (req.getPriority() < 1) throw new IllegalArgumentException("priority must be >= 1");
            cfg.setPriority(req.getPriority());
        }
        if (req.getRefreshIntervalSeconds() != null) {
            if (req.getRefreshIntervalSeconds() < 60) {
                throw new IllegalArgumentException("refreshIntervalSeconds must be >= 60");
            }
            cfg.setRefreshIntervalSeconds(req.getRefreshIntervalSeconds());
        }
        if (req.getTimeoutMs() != null) {
            if (req.getTimeoutMs() < 1000 || req.getTimeoutMs() > 60000) {
                throw new IllegalArgumentException("timeoutMs must be between 1000 and 60000");
            }
            cfg.setTimeoutMs(req.getTimeoutMs());
        }
        if (req.getBaseUrl() != null) {
            String trimmed = req.getBaseUrl().trim();
            if (!trimmed.isEmpty() && !(trimmed.startsWith("https://") || trimmed.startsWith("http://"))) {
                throw new IllegalArgumentException("baseUrl must start with https:// or http://");
            }
            cfg.setBaseUrl(trimmed.isEmpty() ? null : stripTrailingSlash(trimmed));
        }
        if (req.getSupportedRegions() != null) {
            cfg.setSupportedRegions(req.getSupportedRegions().trim());
        }
        if (Boolean.TRUE.equals(req.getPreferred())) {
            List<ProviderConfig> sameCat = configRepository.findByCategoryOrderByPriorityAsc(cfg.getCategory());
            for (ProviderConfig other : sameCat) {
                if (!other.getProviderKey().equals(key) && Boolean.TRUE.equals(other.getIsPreferred())) {
                    other.setIsPreferred(false);
                    configRepository.save(other);
                }
            }
            cfg.setIsPreferred(true);
        } else if (Boolean.FALSE.equals(req.getPreferred())) {
            cfg.setIsPreferred(false);
        }
        configRepository.save(cfg);

        ProviderHealth health = healthRepository.findById(key)
                .orElse(ProviderHealth.builder().providerKey(key).build());
        if (!Boolean.TRUE.equals(cfg.getEnabled())) {
            health.setStatus("DISABLED");
        } else if ("DISABLED".equals(health.getStatus())) {
            health.setStatus(resolveCredential(key).isPresent() ? "DEGRADED" : "UNCONFIGURED");
        }
        healthRepository.save(health);

        String action = Boolean.TRUE.equals(req.getPreferred())
                ? "SET_PREFERRED"
                : (req.getEnabled() != null ? (req.getEnabled() ? "ENABLE" : "DISABLE") : "UPDATE_CONFIG");
        writeAudit(actorUserId, key, action,
                "enabled=" + cfg.getEnabled() + ", preferred=" + cfg.getIsPreferred() + ", priority=" + cfg.getPriority());

        return listStatuses().stream()
                .filter(s -> s.getProviderKey().equals(key))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public void updateCredential(
            String key,
            ProviderDTO.ProviderCredentialRequest req,
            String actorUserId) {
        ProviderConfig cfg = configRepository.findById(key)
                .orElseThrow(() -> new IllegalArgumentException("Unknown provider key: " + key));
        if (req == null || (!hasText(req.getApiKey()) && !(hasText(req.getUsername()) && hasText(req.getPassword())))) {
            throw new IllegalArgumentException("Provide apiKey, or both username and password.");
        }
        Map<String, String> secretMap = new LinkedHashMap<>();
        if (hasText(req.getApiKey())) secretMap.put("apiKey", req.getApiKey().trim());
        if (hasText(req.getUsername())) secretMap.put("username", req.getUsername().trim());
        if (hasText(req.getPassword())) secretMap.put("password", req.getPassword().trim());
        try {
            String json = objectMapper.writeValueAsString(secretMap);
            cfg.setEncryptedCredential(encryptor.encrypt(json));
            configRepository.save(cfg);
            writeAudit(actorUserId, key, "UPDATE_CREDENTIAL", "Encrypted credential updated (secret value redacted).");
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize encrypted provider credential.", ex);
        }
    }

    @Transactional
    public void clearCredential(String key, String actorUserId) {
        ProviderConfig cfg = configRepository.findById(key)
                .orElseThrow(() -> new IllegalArgumentException("Unknown provider key: " + key));
        cfg.setEncryptedCredential(null);
        configRepository.save(cfg);
        writeAudit(actorUserId, key, "CLEAR_CREDENTIAL", "Stored encrypted credential removed.");
    }

    @Transactional
    public void writeAudit(String actorUserId, String providerKey, String action, String details) {
        auditLogRepository.save(ProviderAuditLog.builder()
                .actorUserId(actorUserId)
                .providerKey(providerKey)
                .action(action)
                .details(ProviderRetryExecutor.sanitize(details))
                .createdAt(LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC))
                .build());
    }

    public List<ProviderDTO.ProviderAuditLogDTO> listAuditLogs(String providerKey) {
        List<ProviderAuditLog> logs = (providerKey != null && !providerKey.isBlank())
                ? auditLogRepository.findTop50ByProviderKeyOrderByCreatedAtDesc(providerKey.trim())
                : auditLogRepository.findTop50ByOrderByCreatedAtDesc();
        return logs.stream()
                .map(l -> ProviderDTO.ProviderAuditLogDTO.builder()
                        .id(l.getId())
                        .actorUserId(l.getActorUserId())
                        .providerKey(l.getProviderKey())
                        .action(l.getAction())
                        .details(l.getDetails())
                        .createdAt(l.getCreatedAt() != null ? l.getCreatedAt().toString() + "Z" : null)
                        .build())
                .toList();
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String stripTrailingSlash(String url) {
        if (url == null) return "";
        String t = url.trim();
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }
}

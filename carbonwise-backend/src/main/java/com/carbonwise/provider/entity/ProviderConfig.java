package com.carbonwise.provider.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "provider_configs")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProviderConfig {

    @Id
    @Column(name = "provider_key", length = 50)
    private String providerKey;

    @Column(nullable = false, length = 20)
    private String category; // GRID | WEATHER | RENEWABLE

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Builder.Default
    @Column(nullable = false)
    private Boolean enabled = false;

    @Builder.Default
    @Column(name = "is_preferred", nullable = false)
    private Boolean isPreferred = false;

    @Builder.Default
    @Column(nullable = false)
    private Integer priority = 100;

    @Column(name = "base_url", length = 255)
    private String baseUrl;

    @Column(name = "supported_regions", columnDefinition = "TEXT")
    private String supportedRegions;

    @Builder.Default
    @Column(name = "refresh_interval_seconds", nullable = false)
    private Integer refreshIntervalSeconds = 900;

    @Builder.Default
    @Column(name = "timeout_ms", nullable = false)
    private Integer timeoutMs = 10000;

    @Column(name = "credential_env_key", length = 120)
    private String credentialEnvKey;

    @Column(name = "encrypted_credential", columnDefinition = "TEXT")
    private String encryptedCredential;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now();
        if (enabled == null) enabled = false;
        if (isPreferred == null) isPreferred = false;
        if (priority == null) priority = 100;
        if (refreshIntervalSeconds == null) refreshIntervalSeconds = 900;
        if (timeoutMs == null) timeoutMs = 10000;
    }
}

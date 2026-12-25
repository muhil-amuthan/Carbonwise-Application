package com.carbonwise.provider.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "provider_health")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProviderHealth {

    @Id
    @Column(name = "provider_key", length = 50)
    private String providerKey;

    @Column(nullable = false, length = 30)
    private String status; // HEALTHY | DEGRADED | UNCONFIGURED | RATE_LIMITED | AUTH_FAILED | TIMEOUT | ERROR | DISABLED

    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    @Column(name = "last_success_at")
    private LocalDateTime lastSuccessAt;

    @Column(name = "last_error_code")
    private Integer lastErrorCode;

    @Column(name = "last_error_message", columnDefinition = "TEXT")
    private String lastErrorMessage;

    @Builder.Default
    @Column(name = "consecutive_failures", nullable = false)
    private Integer consecutiveFailures = 0;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(name = "rate_limit_remaining")
    private Integer rateLimitRemaining;

    @Column(name = "rate_limit_reset_at")
    private LocalDateTime rateLimitResetAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now();
        if (consecutiveFailures == null) consecutiveFailures = 0;
    }
}

package com.carbonwise.provider.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "renewable_snapshots")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RenewableSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 64)
    private String region;

    @Column(nullable = false, length = 20)
    private String classification; // MEASURED | ESTIMATED | FORECAST | UNAVAILABLE

    @Column(name = "renewable_percent")
    private Double renewablePercent;

    @Column(name = "fossil_free_percent")
    private Double fossilFreePercent;

    @Column(name = "solar_percent")
    private Double solarPercent;

    @Column(name = "wind_percent")
    private Double windPercent;

    @Column(name = "hydro_percent")
    private Double hydroPercent;

    @Column(name = "other_renewable_percent")
    private Double otherRenewablePercent;

    @Column(name = "solar_mw")
    private Double solarMw;

    @Column(name = "wind_mw")
    private Double windMw;

    @Column(name = "hydro_mw")
    private Double hydroMw;

    @Column(name = "total_mw")
    private Double totalMw;

    @Column(name = "source_note", columnDefinition = "TEXT")
    private String sourceNote;

    @Column(name = "observed_at", nullable = false)
    private LocalDateTime observedAt;

    @Column(name = "fetched_at", nullable = false)
    private LocalDateTime fetchedAt;

    @Builder.Default
    @Column(name = "is_live", nullable = false)
    private Boolean isLive = false;

    @PrePersist
    protected void onCreate() {
        if (fetchedAt == null) fetchedAt = LocalDateTime.now();
        if (isLive == null) isLive = false;
    }
}

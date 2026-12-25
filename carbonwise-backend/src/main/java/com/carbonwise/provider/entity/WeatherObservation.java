package com.carbonwise.provider.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "weather_observations")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WeatherObservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 64)
    private String region;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Column(name = "observation_type", nullable = false, length = 20)
    private String observationType; // CURRENT | FORECAST

    @Column(name = "temperature_c")
    private Double temperatureC;

    @Column(name = "humidity_percent")
    private Double humidityPercent;

    @Column(name = "wind_speed_ms")
    private Double windSpeedMs;

    @Column(name = "cloud_coverage_percent")
    private Double cloudCoveragePercent;

    @Column(name = "weather_condition", length = 80)
    private String weatherCondition;

    @Column(name = "weather_description", length = 200)
    private String weatherDescription;

    @Column(name = "observed_at", nullable = false)
    private LocalDateTime observedAt;

    @Column(name = "fetched_at", nullable = false)
    private LocalDateTime fetchedAt;

    @Builder.Default
    @Column(name = "is_live", nullable = false)
    private Boolean isLive = false;

    @Column(nullable = false, length = 20)
    private String classification; // MEASURED | ESTIMATED | FORECAST | UNAVAILABLE

    @PrePersist
    protected void onCreate() {
        if (fetchedAt == null) fetchedAt = LocalDateTime.now();
        if (isLive == null) isLive = false;
    }
}

package com.carbonwise.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "households")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Household {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false, length = 36)
    private String userId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 255)
    private String address;

    @Column(length = 80)
    private String city;

    @Column(length = 80)
    private String state;

    @Builder.Default
    @Column(nullable = false, length = 80)
    private String country = "India";

    private Double latitude;

    private Double longitude;

    @Builder.Default
    @Column(nullable = false, length = 50)
    private String gridRegion = "UNSUPPORTED";

    @Builder.Default
    @Column(nullable = false, length = 20)
    private String locationSource = "MANUAL";

    @Column(length = 64)
    private String meterNumber;

    private Integer occupants;

    private Double areaSqm;

    @Builder.Default
    @Column(nullable = false)
    private Boolean isPrimary = false;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (country == null || country.isBlank()) country = "India";
        if (gridRegion == null || gridRegion.isBlank()) gridRegion = "UNSUPPORTED";
        if (locationSource == null || locationSource.isBlank()) locationSource = "MANUAL";
        if (isPrimary == null) isPrimary = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}

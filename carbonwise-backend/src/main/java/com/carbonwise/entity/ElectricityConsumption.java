package com.carbonwise.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "electricity_consumptions",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uq_electricity_household_period",
            columnNames = {"household_id", "entry_type", "period_start", "period_end"}
        )
    }
)
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ElectricityConsumption {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "household_id", nullable = false, length = 36)
    private String householdId;

    @Column(name = "user_id", nullable = false, length = 36)
    private String userId;

    @Column(name = "entry_type", nullable = false, length = 20)
    private String entryType;

    @Column(name = "consumption_kwh", nullable = false)
    private Double consumptionKwh;

    @Column(name = "meter_reading")
    private Double meterReading;

    @Column(name = "previous_meter_reading")
    private Double previousMeterReading;

    @Column(name = "period_start", nullable = false)
    private LocalDateTime periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDateTime periodEnd;

    @Builder.Default
    @Column(name = "reading_source", nullable = false, length = 25)
    private String readingSource = "MANUAL";

    @Column(name = "meter_id", length = 64)
    private String meterId;

    @Column(length = 255)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (readingSource == null || readingSource.isBlank()) readingSource = "MANUAL";
    }
}

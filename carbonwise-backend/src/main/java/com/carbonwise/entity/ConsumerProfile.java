package com.carbonwise.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "consumer_profiles")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ConsumerProfile {
    @Id @Column(length = 36)
    private String userId;
    @Column(length = 255, nullable = false)
    private String address;
    @Column(length = 64)
    private String meterNumber;
    @Column(nullable = false)
    private Integer householdSize;
}

package com.carbonwise.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "industry_profiles")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class IndustryProfile {
    @Id @Column(length = 36)
    private String userId;
    @Column(length = 120, nullable = false)
    private String companyName;
    @Column(length = 100, nullable = false)
    private String industryType;
    @Column(length = 255, nullable = false)
    private String facilityAddress;
}

package com.carbonwise.dto;

import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HouseholdDTO {
    private String id;
    private String userId;
    private String name;
    private String address;
    private String city;
    private String state;
    private String country;
    private Double latitude;
    private Double longitude;
    private String gridRegion;
    private String gridRegionLabel;
    private String gridRegionNote;
    private Boolean gridRegionSupported;
    private String locationSource;
    private String meterNumber;
    private Integer occupants;
    private Double areaSqm;
    private Boolean isPrimary;
    private String createdAt;
    private String updatedAt;
}

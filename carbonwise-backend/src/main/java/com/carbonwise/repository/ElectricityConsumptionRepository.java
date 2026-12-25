package com.carbonwise.repository;

import com.carbonwise.entity.ElectricityConsumption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface ElectricityConsumptionRepository extends JpaRepository<ElectricityConsumption, String> {
    List<ElectricityConsumption> findByHouseholdIdOrderByPeriodStartDesc(String householdId);
    List<ElectricityConsumption> findByHouseholdIdAndEntryTypeOrderByPeriodStartDesc(String householdId, String entryType);
    boolean existsByHouseholdIdAndEntryTypeAndPeriodStartAndPeriodEnd(
        String householdId,
        String entryType,
        LocalDateTime periodStart,
        LocalDateTime periodEnd
    );
    void deleteByHouseholdId(String householdId);
}

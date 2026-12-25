package com.carbonwise.repository;

import com.carbonwise.entity.Household;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HouseholdRepository extends JpaRepository<Household, String> {
    List<Household> findByUserIdOrderByIsPrimaryDescCreatedAtDesc(String userId);
    Optional<Household> findByIdAndUserId(String id, String userId);
    long countByUserId(String userId);
}

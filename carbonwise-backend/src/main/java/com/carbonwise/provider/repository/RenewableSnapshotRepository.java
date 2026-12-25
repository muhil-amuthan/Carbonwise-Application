package com.carbonwise.provider.repository;

import com.carbonwise.provider.entity.RenewableSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RenewableSnapshotRepository extends JpaRepository<RenewableSnapshot, Long> {
    Optional<RenewableSnapshot> findTopByRegionOrderByObservedAtDesc(String region);
}

package com.carbonwise.provider.repository;

import com.carbonwise.provider.entity.WeatherObservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WeatherObservationRepository extends JpaRepository<WeatherObservation, Long> {
    Optional<WeatherObservation> findTopByRegionAndObservationTypeOrderByObservedAtDesc(
            String region, String observationType);

    List<WeatherObservation> findByRegionAndObservationTypeOrderByObservedAtAsc(
            String region, String observationType);
}

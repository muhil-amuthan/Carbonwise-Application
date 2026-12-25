package com.carbonwise.provider.repository;

import com.carbonwise.provider.entity.ProviderHealth;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProviderHealthRepository extends JpaRepository<ProviderHealth, String> {
}

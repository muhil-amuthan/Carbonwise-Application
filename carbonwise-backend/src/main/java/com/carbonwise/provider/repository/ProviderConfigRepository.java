package com.carbonwise.provider.repository;

import com.carbonwise.provider.entity.ProviderConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProviderConfigRepository extends JpaRepository<ProviderConfig, String> {
    List<ProviderConfig> findByCategoryOrderByPriorityAsc(String category);
    List<ProviderConfig> findAllByOrderByCategoryAscPriorityAsc();
}

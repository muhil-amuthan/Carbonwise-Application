package com.carbonwise.provider.repository;

import com.carbonwise.provider.entity.ProviderAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProviderAuditLogRepository extends JpaRepository<ProviderAuditLog, Long> {
    List<ProviderAuditLog> findTop50ByOrderByCreatedAtDesc();
    List<ProviderAuditLog> findTop50ByProviderKeyOrderByCreatedAtDesc(String providerKey);
}

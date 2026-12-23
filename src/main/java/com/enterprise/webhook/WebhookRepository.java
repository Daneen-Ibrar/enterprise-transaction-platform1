package com.enterprise.webhook;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WebhookRepository extends JpaRepository<WebhookConfig, Long> {

    /**
     * Tenant-filtered findById. JPQL goes through the query path, so the Hibernate
     * @Filter(tenantFilter) applies — unlike EntityManager.find(), which bypasses it.
     */
    @Query("select w from WebhookConfig w where w.id = :id")
    Optional<WebhookConfig> findById(@Param("id") Long id);

    List<WebhookConfig> findByEventTypeAndActiveTrue(String eventType);
    List<WebhookConfig> findByActiveTrue();

    boolean existsByTenantIdAndEventTypeAndUrl(Long tenantId, String eventType, String url);

    boolean existsByTenantIdAndEventTypeAndUrlAndIdNot(
            Long tenantId, String eventType, String url, Long id);

    @Query("SELECT w FROM WebhookConfig w WHERE w.tenantId = :tenantId")
    List<WebhookConfig> findAllByTenantId(@Param("tenantId") Long tenantId);

    // ✅ Explicit cross-tenant query — no more native bypass. The service layer
    //    must verify the caller is a SUPER_ADMIN before invoking this.
    @Query(value = "SELECT * FROM webhook_config ORDER BY id", nativeQuery = true)
    List<WebhookConfig> findAllCrossTenant();
}
package com.enterprise.health;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Filter;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Fails readiness if the tenant filter can't be enabled.
 *
 * This catches the P0-1 scenario: if TenantFilterDefinition failed to
 * register at startup, or the filter was somehow not available, every
 * @Filter(tenantFilter) query would silently leak cross-tenant data.
 *
 * A failing readiness probe means Kubernetes takes the pod out of
 * rotation — the pod is "up" but unhealthy, which is exactly right.
 */
@Component
public class TenantFilterHealthIndicator implements HealthIndicator {

    private static final Logger log = LoggerFactory.getLogger(TenantFilterHealthIndicator.class);

    private final EntityManagerFactory emf;

    public TenantFilterHealthIndicator(EntityManagerFactory emf) {
        this.emf = emf;
    }

    @Override
    public Health health() {
        try (Session session = emf.unwrap(SessionFactory.class).openSession()) {
            Filter f = session.enableFilter("tenantFilter");
            f.setParameter("tenantId", 1L);
            session.disableFilter("tenantFilter");
            return Health.up()
                    .withDetail("filter", "tenantFilter")
                    .withDetail("status", "registered")
                    .build();
        } catch (Exception e) {
            log.error("Tenant filter health check FAILED — cross-tenant leak risk", e);
            return Health.down()
                    .withDetail("filter", "tenantFilter")
                    .withDetail("status", "unavailable")
                    .withDetail("error", e.getMessage())
                    .build();
        }
    }
}
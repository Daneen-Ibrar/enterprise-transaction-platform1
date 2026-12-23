package com.enterprise.aop;

import com.enterprise.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.hibernate.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.data.repository.Repository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Ensures the Hibernate "tenantFilter" is enabled for the tenant of the
 * current request before every Spring Data repository call.
 *
 * CRITICAL: the pointcut uses `this(Repository)` (matches the proxy) rather
 * than `execution(* com.enterprise..*Repository.*(..))` (matches only methods
 * DECLARED in the interface). findById / save / findAll / deleteAll are
 * inherited from JpaRepository and were previously bypassing the aspect
 * entirely — which meant cross-tenant findById/findAll returned other
 * tenants' rows.
 */
@Aspect
@Component
@Order(1)
public class TenantFilterAspect {

    private static final Logger log = LoggerFactory.getLogger(TenantFilterAspect.class);

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * Match: any method invocation on a Spring Data Repository (including
     * inherited CrudRepository / JpaRepository / PagingAndSortingRepository
     * methods, and the generated SimpleJpaRepository implementation).
     */
    @Around("this(org.springframework.data.repository.Repository)")
    public Object aroundRepositoryMethod(ProceedingJoinPoint joinPoint) throws Throwable {
        boolean enabled = false;
        Session session = null;
        try {
            // SUPER_ADMIN bypass — matches previous behaviour.
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
                boolean isSuperAdmin = auth.getAuthorities().stream()
                        .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
                if (isSuperAdmin) {
                    return joinPoint.proceed();
                }
            }

            Long tenantId = TenantContext.getTenantId();
            if (tenantId == null) {
                // No tenant in context — allowed only for background jobs
                // / anonymous flows. Proceed without enabling the filter.
                return joinPoint.proceed();
            }

            session = entityManager.unwrap(Session.class);
            session.enableFilter(TenantFilterDefinition.FILTER_NAME)
                    .setParameter(TenantFilterDefinition.PARAM_NAME, tenantId);
            enabled = true;

            return joinPoint.proceed();
        } catch (org.hibernate.UnknownFilterException e) {
            log.error("❌ tenantFilter NOT registered — cross-tenant leak risk! " +
                      "Call: {}", joinPoint.getSignature().toShortString(), e);
            throw new IllegalStateException(
                    "tenantFilter is not registered; refusing to execute repository method " +
                    joinPoint.getSignature().toShortString(), e);
        } finally {
            if (enabled && session != null && session.isOpen()) {
                try {
                    session.disableFilter(TenantFilterDefinition.FILTER_NAME);
                } catch (Exception ignored) {
                    // Session may already be closed — safe to ignore.
                }
            }
        }
    }
}
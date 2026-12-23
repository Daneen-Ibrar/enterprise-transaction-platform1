package com.enterprise.xero.initializer;

import com.enterprise.feature.FeatureFlagService;
import com.enterprise.tenant.Tenant;
import com.enterprise.tenant.TenantContext;
import com.enterprise.tenant.TenantRepository;
import com.enterprise.xero.service.XeroOAuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Startup check for Xero connections.
 *
 * NOT annotated @Transactional. Reason:
 *
 *   FeatureFlagService.setEnabledForTenant(...) is @Transactional(REQUIRES_NEW).
 *   If the startup check wrapped the loop in a @Transactional method, and any
 *   call threw, the outer transaction would be marked rollback-only. The
 *   ApplicationRunner would then return "successfully", but Spring's commit
 *   would throw UnexpectedRollbackException — crashing context startup and
 *   every test that depends on it.
 *
 *   Running each tenant's setEnabledForTenant call in its own REQUIRES_NEW
 *   transaction (which FeatureFlagService already does) isolates failures
 *   per tenant. If one tenant fails, the others still succeed; startup
 *   proceeds; the exception is logged, not thrown.
 */
@Component
public class XeroStartupCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(XeroStartupCheck.class);

    private final XeroOAuthService xeroOAuthService;
    private final FeatureFlagService featureFlagService;
    private final TenantRepository tenantRepository;

    public XeroStartupCheck(XeroOAuthService xeroOAuthService,
                            FeatureFlagService featureFlagService,
                            TenantRepository tenantRepository) {
        this.xeroOAuthService = xeroOAuthService;
        this.featureFlagService = featureFlagService;
        this.tenantRepository = tenantRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("🔍 Starting Xero connection check...");

        try {
            List<Tenant> tenants = tenantRepository.findAll();
            boolean anyConnected = false;

            for (Tenant tenant : tenants) {
                try {
                    // ✅ Set TenantContext explicitly — previous version relied
                    //    on ambient context, so every tenant's setEnabled call
                    //    actually ran against tenant 1.
                    TenantContext.setTenantId(tenant.getId());

                    boolean isConnected = xeroOAuthService.isConnected(tenant.getId());

                    if (isConnected) {
                        log.info("✅ Tenant {} is connected to Xero", tenant.getId());
                        anyConnected = true;
                    } else {
                        log.info("🔌 Tenant {} is NOT connected to Xero — disabling auto-sync",
                                tenant.getId());
                        try {
                            // ✅ setEnabledForTenant uses the explicit tenantId.
                            //    No reliance on TenantContext inside.
                            featureFlagService.setEnabledForTenant(
                                    "XERO_AUTO_SYNC", false, tenant.getId());
                        } catch (Exception e) {
                            log.warn("⚠️ Could not disable XERO_AUTO_SYNC for tenant {}: {}",
                                    tenant.getId(), e.getMessage());
                        }
                    }
                } catch (Exception e) {
                    log.warn("⚠️ Error checking Xero connection for tenant {}: {}",
                            tenant.getId(), e.getMessage());
                } finally {
                    TenantContext.clear();
                }
            }

            if (anyConnected) {
                log.info("✅ Xero connected for at least one tenant — features available");
            } else {
                log.info("ℹ️ Xero NOT connected for any tenant — Xero auto-sync disabled globally");
            }
        } catch (Exception e) {
            // Belt-and-suspenders: even if tenantRepository.findAll() throws,
            // startup must not crash. Log and continue.
            log.error("❌ Xero startup check failed: {}", e.getMessage(), e);
        }
    }
}
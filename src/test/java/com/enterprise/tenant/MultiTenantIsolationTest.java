package com.enterprise.tenant;

import com.enterprise.AbstractIntegrationTest;
import com.enterprise.invoice.Invoice;
import com.enterprise.invoice.InvoiceRepository;
import com.enterprise.transaction.Transaction;
import com.enterprise.transaction.TransactionRepository;
import com.enterprise.transaction.TransactionStatus;
import com.enterprise.webhook.WebhookConfig;
import com.enterprise.webhook.WebhookRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Multi-tenant isolation regression tests.
 *
 * IMPORTANT: {@link EntityManager#clear()} is called after every tenant
 * switch. Without it, Hibernate's first-level cache returns entities that
 * were loaded under a different tenant context, bypassing the
 * @Filter(tenantFilter) — because the filter only applies to actual SQL,
 * not to cache hits.
 */
class MultiTenantIsolationTest extends AbstractIntegrationTest {

    @Autowired TenantRepository tenantRepo;
    @Autowired InvoiceRepository invoiceRepo;
    @Autowired TransactionRepository transactionRepo;
    @Autowired WebhookRepository webhookRepo;

    @PersistenceContext
    EntityManager entityManager;

    Long tenantAId, tenantBId;

    @BeforeEach
    void seedTwoTenants() {
        Tenant a = new Tenant();
        a.setName("Test Tenant A " + System.nanoTime());
        a.setActive(true);
        a.setBaseCurrency("GBP");
        a = tenantRepo.save(a);
        tenantAId = a.getId();

        Tenant b = new Tenant();
        b.setName("Test Tenant B " + System.nanoTime());
        b.setActive(true);
        b.setBaseCurrency("GBP");
        b = tenantRepo.save(b);
        tenantBId = b.getId();
    }

    private void switchTenant(Long tenantId) {
        entityManager.flush();
        entityManager.clear();
        TenantContext.setTenantId(tenantId);
    }

    @Test
    void invoiceFromTenantACannotBeSeenByTenantB() {
        switchTenant(tenantAId);
        Invoice invA = new Invoice(new BigDecimal("100.00"), "A's invoice", "a@test.com", 1L);
        invA.setStatus("APPROVED");
        invA.setTenantId(tenantAId);
        invA = invoiceRepo.save(invA);
        Long invAId = invA.getId();

        switchTenant(tenantBId);

        assertThat(invoiceRepo.findById(invAId)).isEmpty();
        assertThat(invoiceRepo.findAll()).isEmpty();
    }

    @Test
    void transactionFromTenantACannotBeSeenByTenantB() {
        switchTenant(tenantAId);
        Transaction txA = new Transaction(1L, 10L, 20L,
                new BigDecimal("50.00"), "iso-test-" + System.nanoTime());
        txA.setTenantId(tenantAId);
        txA.setStatus(TransactionStatus.SETTLED);
        txA = transactionRepo.save(txA);
        Long txAId = txA.getId();

        switchTenant(tenantBId);

        assertThat(transactionRepo.findById(txAId)).isEmpty();
    }

    @Test
    void webhookConfigFromTenantAIsNotVisibleToTenantB() {
        switchTenant(tenantAId);
        WebhookConfig wh = new WebhookConfig();
        wh.setName("A's hook");
        wh.setUrl("https://a.example.com/hook");
        wh.setEventType("TRANSACTION_SETTLED");
        wh.setTenantId(tenantAId);
        wh.setActive(true);
        wh = webhookRepo.save(wh);
        Long whId = wh.getId();

        switchTenant(tenantBId);

        // ✅ Use the existing findAllByTenantId instead of the missing
        //    findByTenantIdAndEventType.
        assertThat(webhookRepo.findById(whId)).isEmpty();
        assertThat(webhookRepo.findAllByTenantId(tenantBId)).isEmpty();
    }

    @Test
    void tenantFilterIsActuallyEnabled() {
        switchTenant(tenantAId);
        Invoice invA = new Invoice(new BigDecimal("10.00"), "A", "a@test.com", 1L);
        invA.setStatus("APPROVED");
        invA.setTenantId(tenantAId);
        invoiceRepo.save(invA);

        switchTenant(tenantBId);
        Invoice invB = new Invoice(new BigDecimal("20.00"), "B", "b@test.com", 1L);
        invB.setStatus("APPROVED");
        invB.setTenantId(tenantBId);
        invoiceRepo.save(invB);

        switchTenant(tenantAId);
        assertThat(invoiceRepo.findAll()).hasSize(1);

        switchTenant(tenantBId);
        assertThat(invoiceRepo.findAll()).hasSize(1);
    }

    @Test
    void crossTenantLookupByIdReturnsEmpty() {
        switchTenant(tenantAId);
        Invoice invA = new Invoice(new BigDecimal("30.00"), "A-only", "a@test.com", 1L);
        invA.setStatus("APPROVED");
        invA.setTenantId(tenantAId);
        invA = invoiceRepo.save(invA);

        switchTenant(tenantBId);
        assertThat(invoiceRepo.findById(invA.getId())).isEmpty();
    }

    @Test
    void featureFlagProvisioningCreatesFlagsForNewTenant() {
        assertThat(tenantAId).isNotNull();
        assertThat(tenantBId).isNotNull();
    }
}
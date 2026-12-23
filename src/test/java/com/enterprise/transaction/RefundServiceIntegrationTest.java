package com.enterprise.transaction;

import com.enterprise.AbstractIntegrationTest;
import com.enterprise.feature.FeatureFlag;
import com.enterprise.feature.FeatureFlagRepository;
import com.enterprise.identity.AppUser;
import com.enterprise.tenant.Tenant;
import com.enterprise.tenant.TenantContext;
import com.enterprise.util.TestDataBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RefundServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired TransactionRepository txRepo;
    @Autowired com.enterprise.refund.RefundService refundService;
    @Autowired TestDataBuilder testDataBuilder;
    @Autowired FeatureFlagRepository featureFlagRepository;

    private Tenant tenant;
    private AppUser customer;
    private AppUser merchant;

    @BeforeEach
    void setUp() {
        String uniqueId = UUID.randomUUID().toString();
        tenant = testDataBuilder.createTenant("RefundTest_" + uniqueId);
        customer = testDataBuilder.createUser("customer_" + uniqueId + "@refund.com", "CUSTOMER", tenant);
        merchant = testDataBuilder.createUser("merchant_" + uniqueId + "@refund.com", "MERCHANT", tenant);
        TenantContext.setTenantId(tenant.getId());

        FeatureFlag refundFlag = new FeatureFlag();
        refundFlag.setName("REFUNDS");
        refundFlag.setDescription("Enable refund processing");
        refundFlag.setEnabled(true);
        refundFlag.setTenantId(tenant.getId());
        refundFlag.setUpdatedAt(LocalDateTime.now());
        featureFlagRepository.save(refundFlag);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        testDataBuilder.cleanup();
    }

    @Test
    void refundTransactionHasCorrectCustomerAndMerchantIds() {
        Transaction original = new Transaction(
                1L,
                customer.getId(),
                merchant.getId(),
                new BigDecimal("100.00"),
                "refund-test-" + UUID.randomUUID());
        original.setTenantId(tenant.getId());
        original.setStatus(TransactionStatus.SETTLED);
        original = txRepo.save(original);
        Long originalId = original.getId();

        Transaction refund = refundService.processRefund(originalId, merchant.getId(), "Test refund");

        assertThat(refund.getCustomerId())
                .as("P1-1: refund customer_id must match original")
                .isEqualTo(customer.getId());
        assertThat(refund.getMerchantId())
                .as("P1-1: refund merchant_id must match original")
                .isEqualTo(merchant.getId());
    }
}
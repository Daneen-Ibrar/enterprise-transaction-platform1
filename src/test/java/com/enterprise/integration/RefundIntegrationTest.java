package com.enterprise.integration;

import com.enterprise.feature.FeatureFlag;
import com.enterprise.feature.FeatureFlagRepository;
import com.enterprise.identity.AppUser;
import com.enterprise.invoice.Invoice;
import com.enterprise.ledger.LedgerEntry;
import com.enterprise.ledger.LedgerRepository;
import com.enterprise.refund.RefundRule;
import com.enterprise.refund.RefundRuleRepository;
import com.enterprise.refund.RefundService;
import com.enterprise.tenant.Tenant;
import com.enterprise.tenant.TenantContext;
import com.enterprise.transaction.PaymentRequest;
import com.enterprise.transaction.Transaction;
import com.enterprise.transaction.TransactionRepository;
import com.enterprise.transaction.TransactionService;
import com.enterprise.transaction.TransactionStatus;
import com.enterprise.util.TestDataBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Transactional
public class RefundIntegrationTest extends BaseIntegrationTest {

    @Autowired private TestDataBuilder testDataBuilder;
    @Autowired private TransactionService transactionService;
    @Autowired private RefundService refundService;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private LedgerRepository ledgerRepository;
    @Autowired private RefundRuleRepository refundRuleRepository;
    @Autowired private FeatureFlagRepository featureFlagRepository;
    @Autowired private StringRedisTemplate redisTemplate;

    private Tenant tenant;
    private AppUser customer;
    private AppUser merchant;
    private AppUser admin;
    private Invoice invoice;
    private Transaction settledTransaction;

    @BeforeEach
    void setUp() {
        String uniqueId = UUID.randomUUID().toString();
        tenant = testDataBuilder.createTenant("RefundTest_" + uniqueId);
        customer = testDataBuilder.createUser("customer_" + uniqueId + "@refund.com", "CUSTOMER", tenant);
        merchant = testDataBuilder.createUser("merchant_" + uniqueId + "@refund.com", "MERCHANT", tenant);
        admin = testDataBuilder.createUser("admin_" + uniqueId + "@refund.com", "ADMIN", tenant);
        TenantContext.setTenantId(tenant.getId());

        // Enable REFUNDS flag for this tenant — insert directly so the row
        // exists regardless of whether FeatureFlagDefaults includes it.
        FeatureFlag refundFlag = new FeatureFlag();
        refundFlag.setName("REFUNDS");
        refundFlag.setDescription("Enable refund processing");
        refundFlag.setEnabled(true);
        refundFlag.setTenantId(tenant.getId());
        refundFlag.setUpdatedAt(LocalDateTime.now());
        featureFlagRepository.save(refundFlag);

        refundRuleRepository.deleteAll();
        RefundRule allowRule = new RefundRule();
        allowRule.setRulePriority(1);
        allowRule.setConditionExpression("#amount <= 1000");
        allowRule.setAction("ALLOW");
        allowRule.setActive(true);
        allowRule.setTenantId(tenant.getId());
        refundRuleRepository.save(allowRule);

        invoice = testDataBuilder.createInvoiceApproved(
                merchant.getId(),
                customer.getEmail(),
                BigDecimal.valueOf(100.00),
                "Refund test invoice"
        );

        String idempotencyKey = UUID.randomUUID().toString();
        PaymentRequest request = new PaymentRequest();
        request.setInvoiceId(invoice.getId());
        request.setCustomerId(customer.getId());
        request.setMerchantId(merchant.getId());
        request.setAmount(invoice.getAmount());
        transactionService.processPayment(request, idempotencyKey);

        settledTransaction = transactionRepository.findAll().stream()
                .filter(tx -> "SETTLED".equals(tx.getStatus().name()))
                .findFirst()
                .orElseThrow();
    }

    @AfterEach
    void tearDown() {
        redisTemplate.keys("idem:*").forEach(key -> redisTemplate.delete(key));
        refundRuleRepository.deleteAll();
        testDataBuilder.cleanup();
        TenantContext.clear();
    }

    @Test
    void shouldProcessRefundSuccessfully() {
        String reason = "Customer requested refund";

        Transaction refund = refundService.processRefund(settledTransaction.getId(), admin.getId(), reason);

        assertThat(refund).isNotNull();
        assertThat(refund.getStatus().name()).isEqualTo("REFUNDED");
        assertThat(refund.getAmount()).isNegative();

        Transaction updatedOriginal = transactionRepository.findById(settledTransaction.getId()).orElseThrow();
        assertThat(updatedOriginal.getStatus().name()).isEqualTo("REFUNDED");

        List<LedgerEntry> refundLedgerEntries = ledgerRepository.findByTransactionId(refund.getId());
        assertThat(refundLedgerEntries).hasSize(2);
    }

    @Test
    void shouldNotRefundNonSettledTransaction() {
        Transaction pendingTx = new Transaction();
        pendingTx.setInvoiceId(invoice.getId());
        pendingTx.setCustomerId(customer.getId());
        pendingTx.setMerchantId(merchant.getId());
        pendingTx.setAmount(BigDecimal.valueOf(50.00));
        pendingTx.setCurrency("GBP");
        pendingTx.setStatus(TransactionStatus.PENDING);
        pendingTx.setIdempotencyKey(UUID.randomUUID().toString());
        pendingTx.setTenantId(tenant.getId());

        Transaction savedPending = transactionRepository.save(pendingTx);
        Long pendingTxId = savedPending.getId();

        // RefundService must throw IllegalStateException for non-SETTLED — see production fix below
        assertThrows(IllegalStateException.class, () ->
                refundService.processRefund(pendingTxId, admin.getId(), "Invalid refund"));
    }

    @Test
    void shouldRejectRefundWhenEligibilityFails() {
        refundRuleRepository.deleteAll();
        RefundRule denyRule = new RefundRule();
        denyRule.setRulePriority(1);
        denyRule.setConditionExpression("#amount > 0");
        denyRule.setAction("DENY");
        denyRule.setActive(true);
        denyRule.setTenantId(tenant.getId());
        refundRuleRepository.save(denyRule);

        assertThrows(RuntimeException.class, () ->
                refundService.processRefund(settledTransaction.getId(), admin.getId(), "Should fail"));
    }
}
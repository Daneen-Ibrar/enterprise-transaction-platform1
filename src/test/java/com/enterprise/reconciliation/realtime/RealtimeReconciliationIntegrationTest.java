package com.enterprise.reconciliation.realtime;

import com.enterprise.reconciliation.ReconciliationDetail;
import com.enterprise.reconciliation.ReconciliationDetailRepository;
import com.enterprise.reconciliation.ReconciliationRecord;
import com.enterprise.reconciliation.ReconciliationRecordRepository;
import com.enterprise.reconciliation.ReconciliationSource;
import com.enterprise.tenant.TenantContext;
import com.enterprise.transaction.Transaction;
import com.enterprise.transaction.TransactionRepository;
import com.enterprise.transaction.TransactionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class RealtimeReconciliationIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:16")
                    .withDatabaseName("test")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", postgres::getJdbcUrl);
        r.add("spring.datasource.username", postgres::getUsername);
        r.add("spring.datasource.password", postgres::getPassword);
        r.add("app.reconciliation.realtime.stream-enabled", () -> "false"); // no Redis in this test
    }

    @Autowired RealtimeReconciliationListener listener;
    @Autowired TransactionRepository txRepo;
    @Autowired ReconciliationRecordRepository recordRepo;
    @Autowired ReconciliationDetailRepository detailRepo;

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void healthyTransactionProducesNoDiscrepancy() {
        Transaction tx = createSettledTransaction(1L, 1L, 10L, 20L, "100.00");
        // Insert matching ledger entries manually (bypassing LedgerService so we
        // don't need the full transaction pipeline)
        insertLedger(tx.getId(), 1L, 10L, "DEBIT", "100.00");
        insertLedger(tx.getId(), 1L, 20L, "CREDIT", "100.00");

        listener.handleInternal(tx.getId(), 1L);

        List<ReconciliationDetail> details =
                detailRepo.findAll().stream()
                        .filter(d -> tx.getId().equals(d.getTransactionId()))
                        .toList();
        assertThat(details).isEmpty();
    }

    @Test
    void missingLedgerCreatesRealtimeDetail() {
        Transaction tx = createSettledTransaction(1L, 1L, 10L, 20L, "50.00");
        // No ledger entries

        listener.handleInternal(tx.getId(), 1L);

        List<ReconciliationDetail> details =
                detailRepo.findAll().stream()
                        .filter(d -> tx.getId().equals(d.getTransactionId()))
                        .toList();
        assertThat(details).hasSize(1);
        assertThat(details.get(0).getDiscrepancyType()).isEqualTo("MISSING_LEDGER");
        assertThat(details.get(0).getRepairStatus()).isEqualTo("REPAIRED"); // auto-repaired
    }

    @Test
    void amountMismatchCreatesRealtimeDetail() {
        Transaction tx = createSettledTransaction(1L, 1L, 10L, 20L, "100.00");
        insertLedger(tx.getId(), 1L, 10L, "DEBIT", "90.00");  // wrong amount
        insertLedger(tx.getId(), 1L, 20L, "CREDIT", "90.00");

        listener.handleInternal(tx.getId(), 1L);

        List<ReconciliationDetail> details =
                detailRepo.findAll().stream()
                        .filter(d -> tx.getId().equals(d.getTransactionId()))
                        .toList();
        assertThat(details).hasSize(1);
        assertThat(details.get(0).getDiscrepancyType()).isEqualTo("AMOUNT_MISMATCH");
        assertThat(details.get(0).getRepairStatus()).isEqualTo("PENDING"); // NOT auto-repaired
    }

    @Test
    void realtimeRecordHasRealtimeSource() {
        Transaction tx = createSettledTransaction(1L, 1L, 10L, 20L, "25.00");
        listener.handleInternal(tx.getId(), 1L);

        List<ReconciliationRecord> records = recordRepo.findAllByTenantId(1L).stream()
                .filter(r -> r.getSource() == ReconciliationSource.REALTIME)
                .toList();
        assertThat(records).isNotEmpty();
        assertThat(records.get(0).getStatus()).isEqualTo("FAIL");
    }

    // ---- helpers ----

    private Transaction createSettledTransaction(Long tenantId, Long invoiceId,
                                                  Long customerId, Long merchantId,
                                                  String amount) {
        TenantContext.setTenantId(tenantId);
        Transaction tx = new Transaction(invoiceId, customerId, merchantId,
                new BigDecimal(amount), "test-" + System.nanoTime());
        tx.setTenantId(tenantId);
        tx.setStatus(TransactionStatus.SETTLED);
        return txRepo.save(tx);
    }

    private void insertLedger(Long txId, Long tenantId, Long accountId,
                              String type, String amount) {
        // Minimal direct insert bypassing LedgerService to control amounts
        // (LedgerService's recordDebit/recordCredit call validateTransactionBalance
        //  which would fail on purpose for the mismatch test)
        TenantContext.setTenantId(tenantId);
        com.enterprise.ledger.LedgerEntry entry = new com.enterprise.ledger.LedgerEntry(
                txId,
                com.enterprise.ledger.EntryType.valueOf(type),
                new BigDecimal(amount),
                new BigDecimal(amount));
        entry.setAccountId(accountId);
        entry.setTenantId(tenantId);
        ledgerRepo.save(entry);
    }

    @Autowired com.enterprise.ledger.LedgerRepository ledgerRepo;
}
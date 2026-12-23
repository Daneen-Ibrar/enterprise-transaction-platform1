package com.enterprise.reconciliation;

import com.enterprise.ledger.LedgerEntry;
import com.enterprise.ledger.LedgerRepository;
import com.enterprise.tenant.TenantContext;
import com.enterprise.transaction.Transaction;
import com.enterprise.transaction.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final TransactionRepository transactionRepository;
    private final LedgerRepository ledgerRepository;
    private final ReconciliationRecordRepository recordRepository;
    private final ReconciliationDetailRepository detailRepository;

    public ReconciliationService(TransactionRepository transactionRepository,
                                 LedgerRepository ledgerRepository,
                                 ReconciliationRecordRepository recordRepository,
                                 ReconciliationDetailRepository detailRepository) {
        this.transactionRepository = transactionRepository;
        this.ledgerRepository = ledgerRepository;
        this.recordRepository = recordRepository;
        this.detailRepository = detailRepository;
    }

    // ============================================================
    // REALTIME: check a single transaction
    // ============================================================
    /**
     * Checks the ledger integrity for a single transaction. Does NOT write
     * to the DB — pure read + return. The caller decides what to do with
     * the outcome (create a detail, auto-repair, alert).
     *
     * This is the same check the nightly run does, just scoped to one tx.
     */
    public ReconciliationCheckResult checkSingleTransaction(Long transactionId) {
        Transaction tx = transactionRepository.findById(transactionId).orElse(null);
        if (tx == null) {
            return ReconciliationCheckResult.skipped(transactionId, "Transaction not found");
        }

        List<LedgerEntry> entries = ledgerRepository.findByTransactionId(transactionId);
        if (entries.isEmpty()) {
            return ReconciliationCheckResult.missingLedger(transactionId, tx.getAmount());
        }

        BigDecimal sumDebit = entries.stream()
                .filter(e -> "DEBIT".equals(e.getEntryType().name()))
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal sumCredit = entries.stream()
                .filter(e -> "CREDIT".equals(e.getEntryType().name()))
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (sumDebit.compareTo(tx.getAmount()) != 0
                || sumCredit.compareTo(tx.getAmount()) != 0) {
            return ReconciliationCheckResult.amountMismatch(
                    transactionId, tx.getAmount(), sumDebit, sumCredit);
        }

        return ReconciliationCheckResult.matched(transactionId, tx.getAmount());
    }

    // ============================================================
    // NIGHTLY: full-table reconciliation (unchanged behaviour)
    // ============================================================
    @Transactional
    public ReconciliationRecord runReconciliation() {
        return runReconciliation(ReconciliationSource.NIGHTLY);
    }

    @Transactional
    public ReconciliationRecord runReconciliation(ReconciliationSource source) {
        Long tenantId = TenantContext.getRequiredTenantId();
        log.info("Starting reconciliation ({}) for tenant {}", source, tenantId);
        LocalDateTime startedAt = LocalDateTime.now();

        int pageSize = 100, page = 0;
        int total = 0, matched = 0, mismatched = 0;
        int missingLedgerCount = 0, amountMismatchCount = 0;
        List<ReconciliationDetail> details = new ArrayList<>();

        Page<Transaction> transactionPage;
        do {
            transactionPage = transactionRepository.findAll(PageRequest.of(page, pageSize));
            List<Transaction> transactions = transactionPage.getContent().stream()
                    .filter(tx -> tenantId.equals(tx.getTenantId()))
                    .toList();
            total += transactions.size();

            if (!transactions.isEmpty()) {
                List<Long> txIds = transactions.stream().map(Transaction::getId).toList();
                List<LedgerEntry> batchEntries = ledgerRepository.findByTransactionIdIn(txIds);
                Map<Long, List<LedgerEntry>> ledgersByTx = batchEntries.stream()
                        .collect(Collectors.groupingBy(LedgerEntry::getTransactionId));

                for (Transaction tx : transactions) {
                    List<LedgerEntry> entries = ledgersByTx.getOrDefault(
                            tx.getId(), Collections.emptyList());

                    if (entries.isEmpty()) {
                        missingLedgerCount++;
                        mismatched++;
                        details.add(buildDetail(tx, tenantId, "MISSING_LEDGER",
                                BigDecimal.ZERO,
                                "No ledger entries found for transaction"));
                        continue;
                    }

                    BigDecimal sumDebit = entries.stream()
                            .filter(e -> "DEBIT".equals(e.getEntryType().name()))
                            .map(LedgerEntry::getAmount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal sumCredit = entries.stream()
                            .filter(e -> "CREDIT".equals(e.getEntryType().name()))
                            .map(LedgerEntry::getAmount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);

                    if (sumDebit.compareTo(tx.getAmount()) != 0
                            || sumCredit.compareTo(tx.getAmount()) != 0) {
                        amountMismatchCount++;
                        mismatched++;
                        details.add(buildDetail(tx, tenantId, "AMOUNT_MISMATCH", sumDebit,
                                String.format("Debit sum: %.2f, Credit sum: %.2f",
                                        sumDebit, sumCredit)));
                    } else {
                        matched++;
                    }
                }
            }
            page++;
        } while (transactionPage.hasNext());

        ReconciliationRecord record = new ReconciliationRecord();
        record.setStartedAt(startedAt);
        record.setCompletedAt(LocalDateTime.now());
        record.setStatus(mismatched == 0 ? "PASS" : "FAIL");
        record.setTotalTransactions(total);
        record.setMatchedTransactions(matched);
        record.setMismatchedTransactions(mismatched);
        record.setMissingLedgerCount(missingLedgerCount);
        record.setAmountMismatchCount(amountMismatchCount);
        record.setDetails(String.format("Total: %d, Matched: %d, Mismatched: %d",
                total, matched, mismatched));
        record.setSource(source);
        record.setTenantId(tenantId);

        ReconciliationRecord savedRecord = recordRepository.save(record);
        for (ReconciliationDetail detail : details) {
            detail.setReconciliationRecord(savedRecord);
            detailRepository.save(detail);
        }

        log.info("Reconciliation ({}) completed: status={}, total={}, mismatched={}",
                source, record.getStatus(), total, mismatched);
        return savedRecord;
    }

    private ReconciliationDetail buildDetail(Transaction tx, Long tenantId,
                                             String discrepancyType,
                                             BigDecimal actualAmount,
                                             String description) {
        ReconciliationDetail detail = new ReconciliationDetail();
        detail.setTransactionId(tx.getId());
        detail.setTenantId(tenantId);
        detail.setDiscrepancyType(discrepancyType);
        detail.setExpectedAmount(tx.getAmount());
        detail.setActualAmount(actualAmount);
        detail.setDescription(description);
        return detail;
    }

    public List<ReconciliationRecord> getRecentReports() {
        return recordRepository.findTop10ByOrderByCreatedAtDesc();
    }

    public List<ReconciliationDetail> getDetailsForRecord(Long recordId) {
        return detailRepository.findByReconciliationRecordId(recordId);
    }
}
package com.enterprise.reconciliation.realtime;

import com.enterprise.events.TransactionSettledEvent;
import com.enterprise.feature.FeatureFlagService;
import com.enterprise.reconciliation.ReconciliationCheckResult;
import com.enterprise.reconciliation.ReconciliationDetail;
import com.enterprise.reconciliation.ReconciliationDetailRepository;
import com.enterprise.reconciliation.ReconciliationRecord;
import com.enterprise.reconciliation.ReconciliationRecordRepository;
import com.enterprise.reconciliation.ReconciliationService;
import com.enterprise.reconciliation.ReconciliationSource;
import com.enterprise.tenant.TenantContext;
import com.enterprise.transaction.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;

/**
 * Fires immediately after a payment settles. Runs the ledger-integrity check
 * for that single transaction, writes a REALTIME reconciliation record, and
 * (if configured) triggers auto-repair.
 *
 * Uses @TransactionalEventListener(phase = AFTER_COMMIT) so:
 *   • The transaction row is COMMITTED — the check sees consistent data.
 *   • If the payment rolls back, no spurious discrepancy is recorded.
 *
 * Runs async so the API response returns in ~200ms even though the check
 * is happening in the background.
 *
 * Feature flag:
 *   The per-tenant feature flag RECONCILIATION_REALTIME is checked at the top
 *   of handleInternal. If the flag service throws (e.g. Xero call fails inside
 *   the XERO_AUTO_SYNC branch of FeatureFlagService), we log a warning and
 *   proceed — realtime reconciliation is a safety net and should not be
 *   disabled by an unrelated subsystem's hiccup.
 */
@Component
public class RealtimeReconciliationListener {

    private static final Logger log = LoggerFactory.getLogger(RealtimeReconciliationListener.class);

    private static final String FEATURE_FLAG = "RECONCILIATION_REALTIME";

    private final ReconciliationService reconciliationService;
    private final ReconciliationRecordRepository recordRepository;
    private final ReconciliationDetailRepository detailRepository;
    private final RealtimeReconciliationProcessor processor;
    private final RealtimeReconciliationProperties properties;
    private final FeatureFlagService featureFlagService;

    public RealtimeReconciliationListener(ReconciliationService reconciliationService,
                                          ReconciliationRecordRepository recordRepository,
                                          ReconciliationDetailRepository detailRepository,
                                          RealtimeReconciliationProcessor processor,
                                          RealtimeReconciliationProperties properties,
                                          FeatureFlagService featureFlagService) {
        this.reconciliationService = reconciliationService;
        this.recordRepository = recordRepository;
        this.detailRepository = detailRepository;
        this.processor = processor;
        this.properties = properties;
        this.featureFlagService = featureFlagService;
    }

    /**
     * Asynchronous — never blocks the payment response.
     * AFTER_COMMIT — never sees uncommitted data.
     * Delegates to {@link #handleInternal} which is the sync path the stream
     * consumer also calls.
     */
    @Async("reconciliationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTransactionSettled(TransactionSettledEvent event) {
        if (!properties.isEnabled()) {
            return;
        }
        Transaction tx = event.getTransaction();
        if (tx == null || tx.getId() == null || tx.getTenantId() == null) {
            return;
        }
        try {
            handleInternal(tx.getId(), tx.getTenantId());
        } catch (Exception e) {
            log.error("Realtime reconciliation failed for tx {}", tx.getId(), e);
        }
    }

    /**
     * Called both from the event listener and the Redis Stream consumer.
     * Uses REQUIRES_NEW so this transaction is independent of the outer
     * payment transaction (which has already committed by the time we run).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleInternal(Long transactionId, Long tenantId) {
        TenantContext.setTenantId(tenantId);
        try {
            // ---- 1. Per-tenant feature flag gate -------------------------
            // Wrapped in try/catch: if the flag service throws (Xero, Redis,
            // DB hiccup), we proceed. The realtime check is a safety net
            // and must not be disabled by unrelated subsystem failures.
            boolean flagEnabled;
            try {
                flagEnabled = featureFlagService.isEnabled(FEATURE_FLAG);
            } catch (Exception e) {
                log.warn("Could not read feature flag {} for tenant {} — defaulting to ENABLED: {}",
                        FEATURE_FLAG, tenantId, e.getMessage());
                flagEnabled = true;
            }
            if (!flagEnabled) {
                log.debug("Realtime reconciliation disabled by feature flag for tenant {}",
                        tenantId);
                processor.recordSkip(tenantId, transactionId, "flag_disabled");
                return;
            }

            // ---- 2. Idempotency guard: skip if checked recently ----------
            long t0 = System.nanoTime();

            boolean alreadyChecked = detailRepository.existsRecentByTransactionId(
                    transactionId, tenantId, LocalDateTime.now().minusMinutes(5));
            if (alreadyChecked) {
                log.debug("Realtime reconciliation: tx {} already checked recently, skipping",
                        transactionId);
                processor.recordSkip(tenantId, transactionId, "recently_checked");
                return;
            }

            // ---- 3. Run the actual check --------------------------------
            ReconciliationCheckResult result =
                    reconciliationService.checkSingleTransaction(transactionId);

            if (result.isHealthy()) {
                processor.recordOk(tenantId, transactionId);
                log.debug("Realtime reconciliation OK for tx {}", transactionId);
                return;
            }

            processor.recordFailure(tenantId, transactionId, result);
            log.warn("Realtime reconciliation detected {} for tx {} (tenant {})",
                    result.outcome(), transactionId, tenantId);

            // ---- 4. Persist a REALTIME record + detail ------------------
            ReconciliationRecord record = new ReconciliationRecord();
            record.setStartedAt(LocalDateTime.now());
            record.setCompletedAt(LocalDateTime.now());
            record.setStatus("FAIL");
            record.setTotalTransactions(1);
            record.setMatchedTransactions(0);
            record.setMismatchedTransactions(1);
            record.setMissingLedgerCount(
                    result.outcome() == ReconciliationCheckResult.Outcome.MISSING_LEDGER ? 1 : 0);
            record.setAmountMismatchCount(
                    result.outcome() == ReconciliationCheckResult.Outcome.AMOUNT_MISMATCH ? 1 : 0);
            record.setDetails(result.description());
            record.setSource(ReconciliationSource.REALTIME);
            record.setTenantId(tenantId);
            ReconciliationRecord savedRecord = recordRepository.save(record);

            ReconciliationDetail detail = new ReconciliationDetail();
            detail.setReconciliationRecord(savedRecord);
            detail.setTenantId(tenantId);
            detail.setTransactionId(transactionId);
            detail.setDiscrepancyType(result.outcome().name());
            detail.setExpectedAmount(result.expectedAmount());
            detail.setActualAmount(result.actualDebit());
            detail.setDescription(result.description());
            ReconciliationDetail savedDetail = detailRepository.save(detail);

            // ---- 5. Auto-repair (if enabled) ----------------------------
            if (properties.isAutoRepair()
                    && result.outcome() == ReconciliationCheckResult.Outcome.MISSING_LEDGER) {
                processor.attemptAutoRepair(savedDetail.getId(), savedRecord.getId(),
                        transactionId, tenantId);
            }

            long latencyMs = (System.nanoTime() - t0) / 1_000_000;
            processor.recordLatency(tenantId, latencyMs);
        } finally {
            TenantContext.clear();
        }
    }
}
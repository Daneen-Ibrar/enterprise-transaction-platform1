package com.enterprise.reconciliation.realtime;

import com.enterprise.reconciliation.ReconciliationAutoFixService;
import com.enterprise.reconciliation.ReconciliationCheckResult;
import com.enterprise.reconciliation.ReconciliationRecordRepository;
import com.enterprise.tenant.TenantContext;
import com.enterprise.webhook.WebhookService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Metrics + auto-repair side of realtime reconciliation.
 *
 * Split out from the listener so that:
 *   • Metrics survive listener exceptions.
 *   • Auto-repair is testable in isolation.
 *   • Webhook fan-out is reused (same signature as the nightly repair path).
 */
@Component
public class RealtimeReconciliationProcessor {

    private static final Logger log = LoggerFactory.getLogger(RealtimeReconciliationProcessor.class);

    private final ReconciliationAutoFixService autoFixService;
    private final ReconciliationRecordRepository recordRepository;
    private final WebhookService webhookService;

    // Metrics
    private final MeterRegistry meterRegistry;
    private final Counter okCounter;
    private final Counter missingLedgerCounter;
    private final Counter amountMismatchCounter;
    private final Counter skipCounter;
    private final Counter autoRepairSuccessCounter;
    private final Counter autoRepairFailureCounter;
    private final Timer latencyTimer;

    public RealtimeReconciliationProcessor(ReconciliationAutoFixService autoFixService,
                                           ReconciliationRecordRepository recordRepository,
                                           WebhookService webhookService,
                                           MeterRegistry meterRegistry) {
        this.autoFixService = autoFixService;
        this.recordRepository = recordRepository;
        this.webhookService = webhookService;
        this.meterRegistry = meterRegistry;

        this.okCounter = Counter.builder("reconciliation.realtime.total")
                .tag("result", "ok").register(meterRegistry);
        this.missingLedgerCounter = Counter.builder("reconciliation.realtime.total")
                .tag("result", "missing_ledger").register(meterRegistry);
        this.amountMismatchCounter = Counter.builder("reconciliation.realtime.total")
                .tag("result", "amount_mismatch").register(meterRegistry);
        this.skipCounter = Counter.builder("reconciliation.realtime.total")
                .tag("result", "skipped").register(meterRegistry);
        this.autoRepairSuccessCounter = Counter.builder("reconciliation.realtime.autorepair")
                .tag("result", "success").register(meterRegistry);
        this.autoRepairFailureCounter = Counter.builder("reconciliation.realtime.autorepair")
                .tag("result", "failure").register(meterRegistry);
        this.latencyTimer = Timer.builder("reconciliation.realtime.latency")
                .description("Time from event receipt to check completion")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(meterRegistry);
    }

    public void recordOk(Long tenantId, Long transactionId) {
        okCounter.increment();
    }

    public void recordSkip(Long tenantId, Long transactionId, String reason) {
        skipCounter.increment();
    }

    public void recordFailure(Long tenantId, Long transactionId, ReconciliationCheckResult result) {
        switch (result.outcome()) {
            case MISSING_LEDGER -> missingLedgerCounter.increment();
            case AMOUNT_MISMATCH -> amountMismatchCounter.increment();
            default -> { /* MATCHED and SKIPPED handled elsewhere */ }
        }
    }

    public void recordLatency(Long tenantId, long latencyMs) {
        latencyTimer.record(latencyMs, TimeUnit.MILLISECONDS);
    }

    /**
     * Auto-repair a realtime MISSING_LEDGER. Uses the existing nightly service
     * so the repair logic is identical.
     *
     * If auto-repair fails, records the failure metric and fires a webhook
     * (so an operator knows to investigate). Never throws — the caller is
     * inside a listener that must not propagate exceptions.
     */
    public void attemptAutoRepair(Long detailId, Long recordId, Long transactionId, Long tenantId) {
        TenantContext.setTenantId(tenantId);
        try {
            autoFixService.repairMissingLedger(detailId, 0L); // 0 = system actor
            autoRepairSuccessCounter.increment();
            log.info("Realtime auto-repair succeeded for tx {} (detail {})", transactionId, detailId);

            // Notify via webhook — operators want to know about self-healing
            try {
                Map<String, Object> payload = new HashMap<>();
                payload.put("eventType", "RECONCILIATION_AUTOREPAIRED");
                payload.put("tenantId", tenantId);
                payload.put("transactionId", transactionId);
                payload.put("detailId", detailId);
                payload.put("recordId", recordId);
                payload.put("source", "REALTIME");
                webhookService.sendWebhooks("RECONCILIATION_AUTOREPAIRED", payload);
            } catch (Exception e) {
                log.warn("Webhook fan-out failed for auto-repair: {}", e.getMessage());
            }
        } catch (Exception e) {
            autoRepairFailureCounter.increment();
            log.error("Realtime auto-repair failed for tx {} (detail {})",
                    transactionId, detailId, e);
        } finally {
            TenantContext.clear();
        }
    }
}
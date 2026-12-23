package com.enterprise.reconciliation;

/**
 * How a {@link ReconciliationRecord} was produced.
 *
 * NIGHTLY  — scheduled run at midnight (ReconciliationScheduler)
 * REALTIME — fired by the realtime listener within ms of a payment settling
 * MANUAL   — triggered by an admin via /admin/reconciliation/run-now
 */
public enum ReconciliationSource {
    NIGHTLY,
    REALTIME,
    MANUAL
}
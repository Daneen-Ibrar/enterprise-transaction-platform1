package com.enterprise.reconciliation;

import java.math.BigDecimal;

/**
 * The outcome of checking a single transaction's ledger integrity.
 *
 * Returned by {@link ReconciliationService#checkSingleTransaction}.
 * The realtime path uses this directly; the nightly path aggregates counts
 * from many of these.
 */
public record ReconciliationCheckResult(
        Outcome outcome,
        Long transactionId,
        BigDecimal expectedAmount,
        BigDecimal actualDebit,
        BigDecimal actualCredit,
        String description
) {
    public enum Outcome {
        MATCHED,
        MISSING_LEDGER,
        AMOUNT_MISMATCH,
        SKIPPED   // e.g. feature disabled or transaction not found
    }

    public boolean isHealthy() {
        return outcome == Outcome.MATCHED;
    }

    public static ReconciliationCheckResult matched(Long txId, BigDecimal amount) {
        return new ReconciliationCheckResult(
                Outcome.MATCHED, txId, amount, amount, amount, "Debit = Credit = Amount");
    }

    public static ReconciliationCheckResult missingLedger(Long txId, BigDecimal expected) {
        return new ReconciliationCheckResult(
                Outcome.MISSING_LEDGER, txId, expected,
                BigDecimal.ZERO, BigDecimal.ZERO, "No ledger entries found for transaction");
    }

    public static ReconciliationCheckResult amountMismatch(
            Long txId, BigDecimal expected, BigDecimal debit, BigDecimal credit) {
        return new ReconciliationCheckResult(
                Outcome.AMOUNT_MISMATCH, txId, expected, debit, credit,
                String.format("Debit sum: %.2f, Credit sum: %.2f (expected %.2f)",
                        debit, credit, expected));
    }

    public static ReconciliationCheckResult skipped(Long txId, String reason) {
        return new ReconciliationCheckResult(
                Outcome.SKIPPED, txId, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, reason);
    }
}
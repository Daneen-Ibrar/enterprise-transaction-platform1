-- ============================================================
-- V124 — Create payment_retry table
--
-- Context: PaymentRetry entity exists (subscription package) but no
-- migration ever created the table. Hibernate ddl-auto=validate
-- fails on "missing table [payment_retry]".
--
-- Idempotent: safe to re-run.
-- ============================================================

CREATE TABLE IF NOT EXISTS payment_retry (
    id               BIGSERIAL PRIMARY KEY,
    subscription_id  BIGINT NOT NULL,
    attempt_number   INT NOT NULL DEFAULT 1,
    max_attempts     INT NOT NULL DEFAULT 3,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    last_attempt_at  TIMESTAMP,
    next_attempt_at  TIMESTAMP,
    error_message    TEXT,
    created_at       TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_payment_retry_subscription
    ON payment_retry(subscription_id);

CREATE INDEX IF NOT EXISTS idx_payment_retry_status_next
    ON payment_retry(status, next_attempt_at);

COMMENT ON TABLE payment_retry
    IS 'Retries for failed subscription billing payments';
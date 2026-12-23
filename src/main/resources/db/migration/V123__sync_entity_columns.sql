-- ============================================================
-- V123 — Sync entity-declared columns that migrations missed
--
-- Root cause: entities gained new @Column fields during P0-P3 work,
-- but no matching Flyway migration was added. With ddl-auto=validate,
-- Hibernate refuses to start on the FIRST missing column, one at a time.
--
-- This migration adds every column the entities declare that a
-- migration may have missed. Every ALTER is idempotent (IF NOT EXISTS).
-- Safe to re-run.
--
-- After this runs, `mvn verify` should reach test execution.
-- ============================================================

-- ============================================================
-- INVOICE
-- ============================================================
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS xero_invoice_id      VARCHAR(255);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS woo_order_id         BIGINT;
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS webhook_url          TEXT;
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS return_url           TEXT;
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS order_key            VARCHAR(255);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS risk_level           VARCHAR(20) DEFAULT 'GREEN';
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS suspicion_reason     TEXT;
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS currency             VARCHAR(3) DEFAULT 'GBP';
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS tax_amount           NUMERIC(19,2);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS tax_rate             NUMERIC(10,4);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS tax_name             VARCHAR(50);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS total_with_tax       NUMERIC(19,2);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS customer_country     VARCHAR(2);
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS is_b2b               BOOLEAN DEFAULT FALSE;
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS version              BIGINT NOT NULL DEFAULT 0;
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS tenant_id            BIGINT;

-- ============================================================
-- TRANSACTION
-- ============================================================
ALTER TABLE transaction ADD COLUMN IF NOT EXISTS transaction_type     VARCHAR(30) NOT NULL DEFAULT 'INVOICE_PAYMENT';
ALTER TABLE transaction ADD COLUMN IF NOT EXISTS subscription_plan_id BIGINT;
ALTER TABLE transaction ADD COLUMN IF NOT EXISTS currency             VARCHAR(3) DEFAULT 'GBP';
ALTER TABLE transaction ADD COLUMN IF NOT EXISTS version              BIGINT NOT NULL DEFAULT 0;
ALTER TABLE transaction ADD COLUMN IF NOT EXISTS tenant_id            BIGINT;

-- ============================================================
-- RECURRING_SCHEDULE
-- ============================================================
ALTER TABLE recurring_schedule ADD COLUMN IF NOT EXISTS tenant_id   BIGINT;
ALTER TABLE recurring_schedule ADD COLUMN IF NOT EXISTS version     BIGINT NOT NULL DEFAULT 0;

-- ============================================================
-- PLATFORM_PLAN
-- ============================================================
ALTER TABLE platform_plan ADD COLUMN IF NOT EXISTS stripe_price_id    VARCHAR(255);
ALTER TABLE platform_plan ADD COLUMN IF NOT EXISTS annual_price_pence INTEGER;

-- ============================================================
-- RATE_LIMIT_CONFIG
-- ============================================================
ALTER TABLE rate_limit_config ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP;
ALTER TABLE rate_limit_config ADD COLUMN IF NOT EXISTS version    BIGINT NOT NULL DEFAULT 0;

-- ============================================================
-- RATE_LIMIT_VIOLATION (no version on entity; just confirm tenant)
-- ============================================================
ALTER TABLE rate_limit_violation ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- AUDIT_EVENT
-- ============================================================
ALTER TABLE audit_event ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- ============================================================
-- RULE_AUDIT
-- ============================================================
ALTER TABLE rule_audit ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- XERO_TOKEN
-- ============================================================
ALTER TABLE xero_token ADD COLUMN IF NOT EXISTS tenant_id       BIGINT;
ALTER TABLE xero_token ADD COLUMN IF NOT EXISTS client_id       VARCHAR(255);
ALTER TABLE xero_token ADD COLUMN IF NOT EXISTS client_secret   VARCHAR(255);
ALTER TABLE xero_token ADD COLUMN IF NOT EXISTS updated_at      TIMESTAMP;

-- ============================================================
-- REPORT_CONFIG (tenant_id was added in V67, but confirm)
-- ============================================================
ALTER TABLE report_config ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- CUSTOMER_RECEIPT
-- ============================================================
ALTER TABLE customer_receipt ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- NOTIFICATION
-- ============================================================
ALTER TABLE notification ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- EMAIL_LOG
-- ============================================================
ALTER TABLE email_log ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- PRIVATE_MESSAGE
-- ============================================================
ALTER TABLE private_message ADD COLUMN IF NOT EXISTS tenant_id BIGINT;

-- ============================================================
-- SUPPORTING indexes for the columns we just ensured
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_invoice_xero_invoice_id
    ON invoice(xero_invoice_id);
CREATE INDEX IF NOT EXISTS idx_invoice_woo_order_id
    ON invoice(woo_order_id);
CREATE INDEX IF NOT EXISTS idx_transaction_subscription_plan
    ON transaction(subscription_plan_id);
CREATE INDEX IF NOT EXISTS idx_transaction_type
    ON transaction(transaction_type);

-- ============================================================
-- FINAL CHECK — informational only; does NOT fail the migration
-- ============================================================
DO $$
DECLARE
    missing_count INT := 0;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                    WHERE table_schema='public' AND table_name='invoice'
                      AND column_name='xero_invoice_id') THEN
        missing_count := missing_count + 1;
        RAISE NOTICE 'V123: invoice.xero_invoice_id STILL missing';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                    WHERE table_schema='public' AND table_name='invoice'
                      AND column_name='version') THEN
        missing_count := missing_count + 1;
        RAISE NOTICE 'V123: invoice.version STILL missing';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                    WHERE table_schema='public' AND table_name='transaction'
                      AND column_name='transaction_type') THEN
        missing_count := missing_count + 1;
        RAISE NOTICE 'V123: transaction.transaction_type STILL missing';
    END IF;

    IF missing_count = 0 THEN
        RAISE NOTICE 'V123: spot checks passed — all key columns present';
    END IF;
END $$;
-- ============================================================
-- V122 — Add missing version columns to every @Version entity
--
-- Context: multiple entities added @Version after their table was
-- created by an earlier migration. With spring.jpa.hibernate.ddl-auto=validate,
-- Hibernate refuses to start until every @Version entity has a version column.
--
-- This migration adds the column to every known table that needs it, in one pass.
-- Idempotent: each ADD is guarded by an information_schema check.
-- ============================================================

DO $$
DECLARE
    tables_needing_version TEXT[] := ARRAY[
        -- Explicitly known to be missing (V122 diagnosis)
        'generated_report',
        'customer_receipt',
        'report_config',

        -- Known @Version entities from P0/P1/P2/P3 work
        'dispute',
        'dispute_evidence',
        'customer_profile',
        'subscription_plan',
        'subscription_request',
        'subscription_usage',
        'customer_subscription',
        'reconciliation_record',
        'reconciliation_detail',
        'job',
        'refund',
        'invoice',
        'transaction',
        'approval_rule',
        'refund_rule',
        'suspicion_rule',
        'tax_rule',
        'rate_limit_config',
        'rate_limit_violation',
        'audit_event',
        'webhook_config',
        'webhook_delivery',
        'feature_flag',
        'xero_token',
        'retry_policy',
        'circuit_breaker_policy',
        'circuit_breaker_state',
        'backoff_policy',
        'failure_classification_rule',
        'rule_audit',
        'user_activity_log',
        'notification',
        'email_log',
        'platform_plan',
        'signup_request',
        'password_reset_token'
    ];
    t TEXT;
    has_table BOOLEAN;
    has_col BOOLEAN;
BEGIN
    FOREACH t IN ARRAY tables_needing_version LOOP
        -- Skip tables that don't exist
        SELECT EXISTS (
            SELECT 1 FROM information_schema.tables
             WHERE table_schema = 'public' AND table_name = t
        ) INTO has_table;
        IF NOT has_table THEN
            RAISE NOTICE 'V122: table % does not exist — skipping', t;
            CONTINUE;
        END IF;

        -- Skip tables that already have a version column
        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
             WHERE table_schema = 'public' AND table_name = t AND column_name = 'version'
        ) INTO has_col;
        IF has_col THEN
            RAISE NOTICE 'V122: % already has version — skipping', t;
            CONTINUE;
        END IF;

        EXECUTE format('ALTER TABLE %I ADD COLUMN version BIGINT NOT NULL DEFAULT 0', t);
        RAISE NOTICE 'V122: added version to %', t;
    END LOOP;
END $$;
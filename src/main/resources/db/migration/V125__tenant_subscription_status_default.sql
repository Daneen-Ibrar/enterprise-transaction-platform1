-- ============================================================
-- V125 — Ensure tenant.subscription_status has a sane default
--
-- Context: V110 added the column without DEFAULT. V107 tried to
-- add it with DEFAULT 'TRIAL' but skipped because the column already
-- existed. Result: any INSERT that doesn't set subscription_status
-- (e.g. test fixtures) fails with NOT NULL violation.
--
-- Idempotent.
-- ============================================================

DO $$
DECLARE has_default BOOLEAN;
BEGIN
    SELECT (column_default IS NOT NULL) INTO has_default
      FROM information_schema.columns
     WHERE table_schema='public'
       AND table_name='tenant'
       AND column_name='subscription_status';

    IF NOT has_default THEN
        ALTER TABLE tenant
            ALTER COLUMN subscription_status SET DEFAULT 'TRIAL';
        RAISE NOTICE 'V125: added DEFAULT ''TRIAL'' to tenant.subscription_status';
    ELSE
        RAISE NOTICE 'V125: tenant.subscription_status already has a default';
    END IF;
END $$;
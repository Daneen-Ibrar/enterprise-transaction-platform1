-- ============================================================
-- V123 — Real-time reconciliation: source column + feature flag + indexes
--
-- Context: Reconciliation currently runs nightly. Real-time reconciliation
-- checks each transaction's ledger integrity within milliseconds of settle,
-- catching discrepancies that would otherwise be invisible for up to 24h.
-- ============================================================

-- 1. Distinguish how a reconciliation record was produced
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name   = 'reconciliation_record'
           AND column_name  = 'source'
    ) THEN
        ALTER TABLE reconciliation_record
            ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'NIGHTLY';
        RAISE NOTICE 'V123: added reconciliation_record.source';
    ELSE
        RAISE NOTICE 'V123: reconciliation_record.source already exists';
    END IF;
END $$;

-- 2. Index for filtering by source (dashboard will show realtime vs nightly)
CREATE INDEX IF NOT EXISTS idx_recon_record_tenant_source_created
    ON reconciliation_record(tenant_id, source, created_at DESC);

-- 3. Index to speed up "did this transaction already get reconciled?" checks
--    (used by the realtime listener's idempotency guard)
CREATE INDEX IF NOT EXISTS idx_recon_detail_tx_created
    ON reconciliation_detail(transaction_id, created_at DESC);

-- 4. Seed the RECONCILIATION_REALTIME flag for every tenant
INSERT INTO feature_flag (name, enabled, description, tenant_id, updated_at)
SELECT 'RECONCILIATION_REALTIME', true,
       'Run ledger-integrity check immediately after each payment settles',
       t.id, NOW()
  FROM tenant t
 WHERE NOT EXISTS (
    SELECT 1 FROM feature_flag f
     WHERE f.name = 'RECONCILIATION_REALTIME'
       AND f.tenant_id = t.id
 );
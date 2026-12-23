-- V124 — Ensure RECONCILIATION_REALTIME is enabled for all tenants.
-- V123 seeded it but a prior migration (V91) had already inserted the
-- same flag name with enabled=false, so the INSERT ... WHERE NOT EXISTS
-- in V123 was a no-op.
UPDATE feature_flag
   SET enabled = true
 WHERE name = 'RECONCILIATION_REALTIME';
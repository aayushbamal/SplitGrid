-- Least-privilege runtime and setup grants applied by sg_owner AFTER Flyway migrations.
-- Matches SECURITY.md: zero DELETE, zero DDL, zero UPDATE on ledger/audit/users/reports.

REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC, sg_setup, sg_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC, sg_setup, sg_app;

-- Setup role (one-shot demo fixture seeding only)
GRANT SELECT, INSERT ON TABLE users TO sg_setup;
GRANT SELECT, INSERT ON TABLE accounts TO sg_setup;

-- Runtime role (sg_app)
GRANT SELECT ON TABLE
  users,
  contracts,
  accounts,
  milestones,
  delivery_proofs,
  disputes,
  idempotency_keys,
  ledger_transactions,
  ledger_entries,
  audit_logs,
  reconciliation_runs,
  outbox_events,
  delivered_events,
  shipments
TO sg_app;

-- Inserts allowed at runtime (no INSERT on users, no DELETE anywhere)
GRANT INSERT ON TABLE
  contracts,
  accounts,
  milestones,
  delivery_proofs,
  disputes,
  idempotency_keys,
  ledger_transactions,
  ledger_entries,
  audit_logs,
  reconciliation_runs,
  outbox_events,
  delivered_events,
  shipments
TO sg_app;

-- Column-specific UPDATE grants only
GRANT UPDATE (status) ON TABLE contracts TO sg_app;
GRANT UPDATE (balance_minor) ON TABLE accounts TO sg_app;
GRANT UPDATE (status) ON TABLE milestones TO sg_app;
GRANT UPDATE (token_digest, issued_by, expires_at, consumed_at, revoked_at) ON TABLE delivery_proofs TO sg_app;
GRANT UPDATE (status, decision, resolved_by, resolution_note, resolved_at) ON TABLE disputes TO sg_app;
GRANT UPDATE (http_status, response_body) ON TABLE idempotency_keys TO sg_app;
GRANT UPDATE (attempts, next_try_at, delivered_at) ON TABLE outbox_events TO sg_app;
GRANT UPDATE (delivery_status, last_event_id, delivered_at, inspection_expires_at, confirmed_at, release_source) ON TABLE shipments TO sg_app;

-- Enforce that sg_app may only create zero-opening ESCROW accounts, never WALLET accounts.
CREATE OR REPLACE FUNCTION enforce_runtime_account_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
  IF CURRENT_USER = 'sg_app' THEN
    IF NEW.kind <> 'ESCROW' OR NEW.opening_minor <> 0 OR NEW.balance_minor <> 0 OR NEW.owner_id IS NOT NULL THEN
      RAISE EXCEPTION 'sg_app may only insert zero-opening ESCROW accounts'
        USING ERRCODE = '42501';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_enforce_runtime_account_insert ON accounts;
CREATE TRIGGER trg_enforce_runtime_account_insert
  BEFORE INSERT ON accounts
  FOR EACH ROW
  EXECUTE FUNCTION enforce_runtime_account_insert();

-- Allow sg_app to validate flyway_schema_history read-only on startup
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.tables
    WHERE table_schema = 'public' AND table_name = 'flyway_schema_history'
  ) THEN
    EXECUTE 'GRANT SELECT ON TABLE flyway_schema_history TO sg_app';
  END IF;
END
$$;

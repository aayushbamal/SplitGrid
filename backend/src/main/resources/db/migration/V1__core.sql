-- SplitGrid V1 core schema (from DATABASE_SCHEMA.md)
-- YSQL / PostgreSQL compatible. Run once via sg_owner before API startup.

CREATE TABLE users (
  id UUID PRIMARY KEY,
  email TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL CHECK (role IN ('CLIENT','WORKER','ADMIN')),
  enabled BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE contracts (
  id UUID PRIMARY KEY,
  client_id UUID NOT NULL REFERENCES users(id),
  worker_id UUID NOT NULL REFERENCES users(id),
  title TEXT NOT NULL,
  total_minor BIGINT NOT NULL CHECK (total_minor BETWEEN 1 AND 100000000),
  status TEXT NOT NULL CHECK (status IN ('CREATED','ACCEPTED','ACTIVE','CLOSED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CHECK (client_id <> worker_id)
);

CREATE TABLE accounts (
  id UUID PRIMARY KEY,
  owner_id UUID UNIQUE REFERENCES users(id),
  contract_id UUID UNIQUE REFERENCES contracts(id),
  kind TEXT NOT NULL CHECK (kind IN ('WALLET','ESCROW')),
  opening_minor BIGINT NOT NULL CHECK (opening_minor >= 0),
  balance_minor BIGINT NOT NULL CHECK (balance_minor >= 0),
  CHECK ((kind='WALLET' AND owner_id IS NOT NULL AND contract_id IS NULL)
      OR (kind='ESCROW' AND owner_id IS NULL AND contract_id IS NOT NULL
          AND opening_minor=0))
);

CREATE TABLE milestones (
  id UUID PRIMARY KEY,
  contract_id UUID NOT NULL REFERENCES contracts(id),
  position INTEGER NOT NULL CHECK (position BETWEEN 1 AND 10),
  amount_minor BIGINT NOT NULL CHECK (amount_minor BETWEEN 1 AND 100000000),
  criteria TEXT NOT NULL,
  due_at TIMESTAMPTZ NOT NULL,
  status TEXT NOT NULL CHECK (status IN
    ('PENDING','SUBMITTED','DISPUTED','RELEASED','REFUNDED')),
  UNIQUE (contract_id,position)
);

CREATE TABLE delivery_proofs (
  milestone_id UUID PRIMARY KEY REFERENCES milestones(id),
  token_digest TEXT NOT NULL UNIQUE,
  issued_by UUID NOT NULL REFERENCES users(id),
  expires_at TIMESTAMPTZ NOT NULL,
  consumed_at TIMESTAMPTZ,
  revoked_at TIMESTAMPTZ,
  CHECK (consumed_at IS NULL OR revoked_at IS NULL)
);

CREATE TABLE disputes (
  id UUID PRIMARY KEY,
  milestone_id UUID NOT NULL UNIQUE REFERENCES milestones(id),
  opened_by UUID NOT NULL REFERENCES users(id),
  reason TEXT NOT NULL CHECK (reason IN ('MISSING_ITEMS','QUALITY','OTHER')),
  details TEXT NOT NULL,
  queue TEXT NOT NULL CHECK (queue IN ('DELIVERY','GENERAL')),
  status TEXT NOT NULL CHECK (status IN ('OPEN','RESOLVED')),
  decision TEXT,
  resolved_by UUID REFERENCES users(id),
  resolution_note TEXT,
  opened_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  resolved_at TIMESTAMPTZ,
  CHECK ((status='OPEN' AND decision IS NULL AND resolved_by IS NULL
          AND resolution_note IS NULL AND resolved_at IS NULL)
      OR (status='RESOLVED' AND decision IS NOT NULL
          AND decision IN ('RELEASE','REFUND') AND resolved_by IS NOT NULL
          AND resolution_note IS NOT NULL AND resolved_at IS NOT NULL))
);

CREATE TABLE idempotency_keys (
  actor_id UUID NOT NULL REFERENCES users(id),
  operation_id UUID NOT NULL,
  request_hash TEXT NOT NULL,
  http_status INTEGER,
  response_body JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (actor_id,operation_id),
  CHECK ((http_status IS NULL AND response_body IS NULL)
      OR (http_status IS NOT NULL AND http_status IN (200,201)
          AND response_body IS NOT NULL))
);

CREATE TABLE ledger_transactions (
  id UUID PRIMARY KEY,
  actor_id UUID NOT NULL,
  operation_id UUID NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('FUND','RELEASE','REFUND')),
  funding_contract_id UUID REFERENCES contracts(id),
  milestone_id UUID REFERENCES milestones(id),
  amount_minor BIGINT NOT NULL CHECK (amount_minor > 0),
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_operation UNIQUE (actor_id,operation_id),
  CONSTRAINT uq_funding UNIQUE (funding_contract_id),
  CONSTRAINT uq_settlement UNIQUE (milestone_id),
  FOREIGN KEY (actor_id,operation_id)
    REFERENCES idempotency_keys(actor_id,operation_id),
  CHECK ((kind='FUND' AND funding_contract_id IS NOT NULL AND milestone_id IS NULL)
      OR (kind IN ('RELEASE','REFUND') AND funding_contract_id IS NULL
          AND milestone_id IS NOT NULL))
);

CREATE TABLE ledger_entries (
  transaction_id UUID NOT NULL REFERENCES ledger_transactions(id),
  account_id UUID NOT NULL REFERENCES accounts(id),
  delta_minor BIGINT NOT NULL CHECK (delta_minor <> 0),
  PRIMARY KEY (transaction_id,account_id)
);

CREATE TABLE audit_logs (
  id UUID PRIMARY KEY,
  actor_id UUID NOT NULL REFERENCES users(id),
  operation_id UUID,
  action TEXT NOT NULL,
  resource_id UUID NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE reconciliation_runs (
  id UUID PRIMARY KEY,
  checked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  violation_count INTEGER NOT NULL CHECK (violation_count >= 0),
  counts JSONB NOT NULL
);

CREATE INDEX ix_client ON contracts(client_id,created_at);
CREATE INDEX ix_worker ON contracts(worker_id,created_at);
CREATE INDEX ix_entries_account ON ledger_entries(account_id);
CREATE INDEX ix_dispute_queue ON disputes(status,queue,opened_at);
CREATE INDEX ix_audit_resource ON audit_logs(resource_id,occurred_at);

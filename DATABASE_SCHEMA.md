# SplitGrid | Database schema and reconciliation

**v1.0 · YSQL · Flyway migration draft**  
Use the first SQL block for `V1__core.sql`. The second is optional `V2__notifications.sql`. Run against the pinned YugabyteDB image before freezing the build. Use a dedicated database named `splitgrid`. The migration owner and runtime role are distinct. Supply UUIDs in Java. Timestamps are UTC instants. All amounts are simulated INR paise. Every wallet has a user owner. Every escrow belongs to a contract. The lab has no foreign exchange or external balances.

## Relationship map

```text
users ──< contracts >── users           (client, worker)
  │           ├── 1 escrow account
  └─ 1 wallet └──< milestones ──┬── 0..1 current proof
                               └── 0..1 dispute
actor + operation ── 0..1 ledger transaction ── 2 entries >── accounts
```

A contract gets its zero-balance escrow and all milestones in its creation transaction. A single nullable unique milestone reference on ledger_transactions excludes any second settlement. A separate nullable unique funding reference enforces one reserve per contract. The CHECK ties each reference to its transfer kind. YSQL permits multiple nulls in these unique columns.

## V1 · core tables

```sql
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
```

## V2 · optional notifications

```sql
CREATE TABLE outbox_events (
  event_id UUID PRIMARY KEY REFERENCES ledger_transactions(id),
  attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  next_try_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  delivered_at TIMESTAMPTZ
);
CREATE TABLE delivered_events (
  event_id UUID PRIMARY KEY REFERENCES outbox_events(event_id),
  delivered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
```

## Write protocol and seed

Create users from a demo-only setup command with passwords supplied at runtime. Use these fixed user IDs.

| Login | Role | UUID |
|---|---|---|
| client@example.test | CLIENT | 00000000-0000-4000-8000-000000000001 |
| worker@example.test | WORKER | 00000000-0000-4000-8000-000000000002 |
| admin@example.test | ADMIN | 00000000-0000-4000-8000-000000000003 |
| other@example.test | CLIENT | 00000000-0000-4000-8000-000000000004 |

 Seed wallet opening and balance pairs of (2000000,2000000), (0,0) and (0,0) for the two parties and unrelated client respectively. The admin has no wallet. Abort on a nonempty fixture unless the setup command verifies exactly the intended seed. Never top up a used wallet as a reset.

Within the [command transaction](ARCHITECTURE.md), guard state updates with the expected prior status and require one affected row. For proof rotation, lock the milestone, verify SUBMITTED and replace the single outstanding digest and expiry. For consumption, require matching digest, live expiry at evaluation time using `clock_timestamp()`, and both timestamp flags null. On dispute set revoked_at for unused proof. Keep already consumed records. All four movements below use distinct transaction IDs and operation keys.

| Movement | Negative entry | Positive entry | Amount in paise |
|---|---|---|---:|
| FUND | Client wallet | Contract escrow | 1000000 |
| RELEASE M1 | Contract escrow | Worker wallet | 300000 |
| RELEASE M2 | Contract escrow | Worker wallet | 400000 |
| REFUND M3 | Contract escrow | Client wallet | 300000 |

## Independent reconciliation

Use one consistent read snapshot. Execute the following checks, count each returned row by check, and save the counts together in reconciliation_runs. The total counts findings, so one corruption can produce several findings. A failed scan produces an unavailable result. No automatic balance repairs. Run on demand in tests and every five seconds in the lab. Display report time alongside the latest receipt.

### Q1 · entry count and conservation

```sql
SELECT t.id
FROM ledger_transactions t LEFT JOIN ledger_entries e ON e.transaction_id=t.id
GROUP BY t.id,t.amount_minor
HAVING COUNT(e.account_id)<>2 OR SUM(e.delta_minor)<>0
    OR MAX(e.delta_minor)<>t.amount_minor OR MIN(e.delta_minor)<>-t.amount_minor;
```

### Q2 · rebuild balances

```sql
SELECT a.id
FROM accounts a LEFT JOIN ledger_entries e ON e.account_id=a.id
GROUP BY a.id,a.opening_minor,a.balance_minor
HAVING a.balance_minor<>a.opening_minor+COALESCE(SUM(e.delta_minor),0)
    OR a.balance_minor<0;
```

### Q3 · reserve, funding and closure

```sql
WITH totals AS (
 SELECT contract_id,SUM(amount_minor) AS agreed,
   SUM(CASE WHEN status IN ('PENDING','SUBMITTED','DISPUTED')
            THEN amount_minor ELSE 0 END) AS held,
   SUM(CASE WHEN status<>'PENDING' THEN 1 ELSE 0 END) AS touched
 FROM milestones GROUP BY contract_id
)
SELECT c.id FROM contracts c
LEFT JOIN totals m ON m.contract_id=c.id
LEFT JOIN accounts a ON a.contract_id=c.id
LEFT JOIN ledger_transactions f ON f.funding_contract_id=c.id
WHERE a.id IS NULL OR m.agreed IS NULL OR m.agreed<>c.total_minor
 OR (c.status IN ('CREATED','ACCEPTED')
     AND (f.id IS NOT NULL OR a.balance_minor<>0 OR m.touched<>0))
 OR (c.status IN ('ACTIVE','CLOSED')
     AND (f.id IS NULL OR f.amount_minor<>c.total_minor OR a.balance_minor<>m.held))
 OR (c.status='CLOSED' AND m.held<>0)
 OR (c.status='ACTIVE' AND m.held=0);
```

### Q4 · terminal states and evidence

```sql
SELECT m.id FROM milestones m
LEFT JOIN ledger_transactions t ON t.milestone_id=m.id
LEFT JOIN disputes d ON d.milestone_id=m.id
LEFT JOIN delivery_proofs p ON p.milestone_id=m.id
WHERE (m.status IN ('PENDING','SUBMITTED','DISPUTED') AND t.id IS NOT NULL)
 OR (m.status IN ('RELEASED','REFUNDED') AND
     (t.id IS NULL OR t.amount_minor<>m.amount_minor OR
      t.kind<>CASE WHEN m.status='RELEASED' THEN 'RELEASE' ELSE 'REFUND' END))
 OR (m.status='DISPUTED' AND COALESCE(d.status,'')<>'OPEN')
 OR (d.status='OPEN' AND m.status<>'DISPUTED')
 OR (d.status='RESOLVED' AND (t.id IS NULL OR d.decision<>t.kind))
 OR (m.status='REFUNDED' AND d.id IS NULL)
 OR (m.status='RELEASED' AND d.id IS NULL AND p.consumed_at IS NULL)
 OR (p.consumed_at IS NOT NULL AND
     (m.status<>'RELEASED' OR d.id IS NOT NULL OR p.consumed_at>=p.expires_at))
 OR (d.id IS NOT NULL AND p.milestone_id IS NOT NULL AND p.revoked_at IS NULL);
```

### Q5 · source and destination

```sql
SELECT t.id FROM ledger_transactions t
LEFT JOIN milestones m ON m.id=t.milestone_id
JOIN contracts c ON c.id=COALESCE(t.funding_contract_id,m.contract_id)
JOIN ledger_entries e ON e.transaction_id=t.id
JOIN accounts a ON a.id=e.account_id
WHERE CASE
 WHEN t.kind='FUND' AND e.delta_minor<0 THEN a.owner_id IS NULL OR a.owner_id<>c.client_id
 WHEN t.kind='FUND' OR e.delta_minor<0 THEN a.contract_id IS NULL OR a.contract_id<>c.id
 WHEN t.kind='REFUND' THEN a.owner_id IS NULL OR a.owner_id<>c.client_id
 ELSE a.owner_id IS NULL OR a.owner_id<>c.worker_id END;
```

### Q6 · committed claims and receipt linkage

```sql
SELECT k.actor_id,k.operation_id FROM idempotency_keys k
LEFT JOIN ledger_transactions t ON t.actor_id=k.actor_id AND t.operation_id=k.operation_id
WHERE k.http_status IS NULL OR k.response_body IS NULL
 OR COALESCE(k.response_body->>'operationId','')<>CAST(k.operation_id AS TEXT)
 OR COALESCE(k.response_body->>'transactionId','')<>COALESCE(CAST(t.id AS TEXT),'');
```

Q1 and Q2 together imply global conservation. Also compare the fixture sum directly to 2000000 in tests. Q6 checks receipt linkage. Fingerprint matching, actor roles, ledger immutability and the no-provisional-commit rule also need service and permission tests. SQL constraints alone do not enforce these cross-row rules.

## Migration discipline

Run Flyway once before starting the application, with migrations in version order. Validate the schema history on every boot. Use a compatible PostgreSQL Flyway module and test its JDBC URL support separately from the runtime smart driver. If a migration fails, inspect the actual objects and history before retrying. Use a fresh isolated lab database for a clean rehearsal. Keep published migrations unchanged and issue a forward migration for changes. See [permissions](SECURITY.md) and [failure tests](TEST_PLAN.md).

## V3 · `SHIPPED_PARCEL` remote physical delivery (`V3__shipped_parcel_verification.sql`)

- Adds `milestones.verification_mode` (`IN_PERSON_QR` \| `SHIPPED_PARCEL`, default `IN_PERSON_QR`) and widens `milestones_status_check` to include `IN_TRANSIT` and `DELIVERED_PENDING_INSPECTION`.
- Adds `shipments` (parallel to `delivery_proofs`, keyed by `milestone_id`) with immutable dispatch columns (`courier_name`, `tracking_number`, `dispatch_note`, `shipped_by`, `dispatched_at`, `inspection_window_seconds`), unique `last_event_id`, `delivery_status` (`IN_TRANSIT` \| `DELIVERED` \| `LOST` \| `RTO`), `delivered_at`, `inspection_expires_at`, `confirmed_at`, and `release_source` (`CLIENT_CONFIRM` \| `AUTO_RELEASE`).
- Adds partial index `ix_shipments_due_auto_release` for due post-inspection auto-releases.
- Seeds disabled internal actor `system@splitgrid.internal` (`00000000-0000-4000-8000-0000000000ff`, `enabled = FALSE`, `password_hash = '!DISABLED!'`) for deterministic `AUTO_RELEASE` and signed courier webhook audit/idempotency attribution.
- Runtime grants (`01_runtime_grants.sql`) give `sg_app` `SELECT`/`INSERT` on `shipments` and column-specific `UPDATE` only on `(delivery_status, last_event_id, delivered_at, inspection_expires_at, confirmed_at, release_source)`.
- `ReconciliationService` (`Q3` and `Q4`) includes `IN_TRANSIT` and `DELIVERED_PENDING_INSPECTION` in held/unsettled checks, prohibits `delivery_proofs` ↔ `shipments` cross-contamination, enforces `AUTO_RELEASE` only after `inspection_expires_at`, and forbids `confirmed_at` on disputed/refunded shipments.

## V4 · Immutable Inspection Window (`V4__lock_inspection_window.sql`)

- Adds nullable `milestones.inspection_window_seconds INTEGER CHECK (inspection_window_seconds IS NULL OR inspection_window_seconds > 0)` (immutable because `sg_app` holds `UPDATE (status)` only on `milestones`).
- `SHIPPED_PARCEL` contracts lock the client-agreed window at creation (minimum `86400`s unless `SHIPMENT_ALLOW_SHORT_INSPECTION=true`); `/ship` no longer accepts a worker-supplied window. Pre-V4 `NULL` rows fall back to the server-side safe default.
- `Q4` additionally rejects any `IN_PERSON_QR` milestone with a non-null `inspection_window_seconds` and any `SHIPPED_PARCEL` shipment whose `inspection_window_seconds` differs from its locked milestone value.

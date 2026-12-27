# SplitGrid

**Simulated INR · No real funds · Local hackathon prototype**

Double-entry milestone escrow backed by a three-node YugabyteDB YSQL cluster (`RF=3`), a Java 21 / Spring Boot 3.5 modular monolith, and a Next.js 16 TypeScript web interface.

`Java 21` · `Spring Boot 3.5.16` · `YugabyteDB 2024.2 (RF=3)` · `Next.js 16.5.3` · `TypeScript` · `Docker Compose`

---

## Overview

When two parties transact across discrete deliveries, trust breaks down at two points: **who moves first**, and **what happens when the network drops mid-payment**. SplitGrid solves both by locking the full agreed amount in escrow upfront, gating each release on a short-lived single-use QR handover proof, and executing every ledger write inside a single `ISOLATION_SERIALIZABLE` transaction guarded by actor-scoped idempotency keys.

| Feature | What It Guarantees |
|---|---|
| **Escrow-first contracts** | Immutable terms and milestone sums in integer paise; full amount reserved before work starts |
| **Single-use QR handover proof** | 32 random bytes (`43`-char base64url, stored as SHA-256 only), `120s` TTL, burned atomically on explicit client confirmation |
| **Crash-safe idempotency** | UUID v4 `Idempotency-Key` scoped per actor; lost replies (`503 UNKNOWN_OUTCOME`) replay the original receipt instead of paying twice |
| **Scoped dispute freezes** | Disputing a `SUBMITTED` milestone revokes its proof and freezes only that milestone's funds into `DELIVERY` or `GENERAL` triage |
| **Replicated ledger (`RF=3`)** | Balanced two-entry postings across a three-zone YugabyteDB cluster with continuous `Q1–Q6` reconciliation checks |

---

## Problem vs. Solution

### What breaks without escrow and idempotency

```mermaid
flowchart LR
    P1["Client pays batch 2"] --> P2["DB commits debit"]
    P2 -.->|"HTTP response drops"| P3["Client sees timeout"]
    P3 --> P4["Client retries payment"]
    P4 --> P5["Second debit posted"]
    P5 --> P6["Duplicate charge for one delivery"]
```

### How SplitGrid prevents it

```mermaid
flowchart LR
    S1["Client confirms QR with Key K"] --> S2["Claim Key K + verify proof + post 2 ledger entries"]
    S2 --> S3["Single serializable commit across RF=3"]
    S3 -.->|"HTTP reply drops (503 UNKNOWN_OUTCOME)"| S4["UI marks pending and keeps Key K"]
    S4 --> S5["GET /operations/K or replay with Key K"]
    S5 --> S6["Original receipt returned (Idempotency-Replayed: true)"]
```

| Failure Mode | Unguarded Payment Flow | SplitGrid Behavior |
|---|---|---|
| Worker finishes, client refuses to pay | Unprotected receivable | Full contract value is already locked in escrow |
| Server crashes mid-commit | Partial balance update or lost state | All-or-nothing `ISOLATION_SERIALIZABLE` commit across `RF=3` |
| Client retries after a dropped reply | Accidental double payout | Same `Idempotency-Key` replays once; new key returns `409 STATE_CONFLICT` |
| One batch arrives short or damaged | Entire contract stalled | Only that milestone freezes; other milestones remain isolated |
| Reused or expired delivery screenshot | False settlement claim | Single-use SHA-256 digest + `120s` DB-clock TTL rejects reuse (`422` / `409`) |

---

## System Architecture

```mermaid
flowchart TD
    subgraph ClientTier["Browser Clients (Isolated Profiles)"]
        U1["Client UI (Memory-only JWT)"]
        U2["Worker UI (Local QR Canvas)"]
        U3["Admin UI (Disputes & Reliability)"]
        IDB["IndexedDB (Non-secret Pending Operation Refs)"]
        U1 --- IDB
    end

    subgraph WebTier["Frontend Container (Next.js 16 Standalone)"]
        PROXY["Same-origin /api/v1 Proxy (CSP, SSRF guard, 15s timeout)"]
    end

    subgraph ApiTier["Backend Container (Spring Boot 3.5.16 Modular Monolith)"]
        SEC["SecurityConfig (Argon2id, HS256 JWT + kid, DB role check)"]
        CMD["CommandRunner (Claim-first idempotency, 4 retries, 8s budget)"]
        LED["LedgerService (Sorted UUID locks, double-entry postings)"]
        PRF["ProofService (32B token, SHA-256, 120s TTL consume CTE)"]
        DSP["DisputeService (Queue triage: DELIVERY / GENERAL)"]
        REC["ReconciliationService (Q1-Q6 read-only snapshot)"]
        OBX["OutboxWorker (SKIP LOCKED event delivery)"]
        PRB["EndpointProbeService (Direct TCP probes)"]
        SEC --> CMD
        CMD --> LED
        CMD --> PRF
        CMD --> DSP
    end

    subgraph DbTier["Three-Node YugabyteDB YSQL Cluster (RF=3)"]
        YB1["splitgrid-yb1 (local.lab.z1)"]
        YB2["splitgrid-yb2 (local.lab.z2)"]
        YB3["splitgrid-yb3 (local.lab.z3)"]
        ROLES["Roles: sg_owner (migrations) | sg_setup (seed) | sg_app (runtime)"]
        YB1 <--> YB2
        YB2 <--> YB3
        YB1 <--> YB3
    end

    subgraph ObsTier["Optional Monitoring Profile"]
        PROM["Prometheus"]
        GRAF["Grafana"]
        PROM --> GRAF
    end

    U1 --> PROXY
    U2 --> PROXY
    U3 --> PROXY
    PROXY --> SEC
    LED -->|"Smart JDBC (42.7.3-yb-7)"| YB1
    LED -->|"Failover / Topology"| YB2
    LED -->|"Failover / Topology"| YB3
    REC --> YB1
    OBX --> YB1
    PRB -.-> YB1
    PRB -.-> YB2
    PRB -.-> YB3
    ApiTier -.->|"/actuator/prometheus"| PROM
```

### Design Principles

- **Modular monolith, zero extra brokers:** All money movement stays inside one local serializable database transaction per command. No Kafka, microservices, blockchain, or Kubernetes.
- **No direct balance edits:** `sg_app` has column-specific `UPDATE` grants only, zero `DELETE`, zero DDL, zero `UPDATE` on ledger/audit tables, and a `BEFORE INSERT` trigger blocking runtime `WALLET` inserts.
- **Explicit client confirmation:** Camera scanning (`html5-qrcode`) and paste fallback only validate and populate the 43-character token format — scanned URLs are never opened and scanning alone never releases funds.
- **No container-kill web endpoint:** Fault injection runs only through guarded WSL2 operator scripts in `chaos/`; the Reliability UI is strictly read-only.

---

## End-to-End Milestone Flow

```mermaid
sequenceDiagram
    actor C as Client
    actor W as Worker
    actor A as Admin
    participant API as SplitGrid API
    participant DB as YugabyteDB (RF=3)

    C->>API: POST /contracts (milestones in integer paise)
    API->>DB: Insert contract + zero-opening escrow row
    W->>API: POST /contracts/{id}/accept
    C->>API: POST /contracts/{id}/fund (Idempotency-Key: K1)
    API->>DB: Claim K1, lock Client & Escrow, debit Client, credit Escrow

    W->>API: POST /milestones/{m1}/submit
    W->>API: POST /milestones/{m1}/proof/qr
    API-->>W: 43-char token (120s TTL, SHA-256 stored in DB)
    W-->>C: Show QR or paste token at handover

    C->>API: POST /milestones/{m1}/verify (Key: K2, token, confirmed=true)
    alt Normal path
        API->>DB: Lock, validate unused proof, burn token, Escrow -> Worker
        API-->>C: 200 Receipt (RELEASED)
    else HTTP reply drops after commit
        API--xC: 503 UNKNOWN_OUTCOME (keep K2)
        C->>API: GET /operations/K2 (or replay with K2)
        API-->>C: 200 Receipt (Idempotency-Replayed: true)
    end

    opt Dispute on a SUBMITTED milestone
        C->>API: POST /milestones/{m3}/dispute (MISSING_ITEMS / QUALITY / OTHER)
        API->>DB: Revoke unused proof, freeze M3 amount, route queue
        A->>API: POST /disputes/{d}/resolve (RELEASE or REFUND + note)
        API->>DB: Atomic payout/refund + close contract if terminal
    end
```

### Milestone State Transitions

```mermaid
stateDiagram-v2
    [*] --> PENDING: Contract created
    PENDING --> SUBMITTED: Worker submits delivery
    SUBMITTED --> RELEASED: Client confirms live 120s QR
    SUBMITTED --> DISPUTED: Either party opens dispute (proof revoked)
    DISPUTED --> RELEASED: Admin ruling RELEASE
    DISPUTED --> REFUNDED: Admin ruling REFUND
    RELEASED --> [*]
    REFUNDED --> [*]
```

---

## Core Financial Invariants (`I1–I7`)

| Guarantee | Enforcement Mechanism |
|---|---|
| **Exact integer math** | Amounts stored as `BIGINT` paise with checked Java `long` arithmetic; floats and scientific notation rejected at JSON deserialization |
| **Balanced double-entry ledger** | Every `FUND`, `RELEASE`, and `REFUND` posts two opposite nonzero entries across distinct accounts |
| **Conservation of funds** | Total account balances always equal total opening balances (`2,000,000` paise in the seeded fixture) |
| **No negative spendable balances** | Guarded SQL debit (`WHERE balance_minor >= :amount`) plus schema `CHECK` constraints |
| **No duplicate funding or settlement** | Unique constraints `uq_funding` and `uq_settlement` + sorted UUID lock order |
| **Actor-scoped idempotency** | `ON CONFLICT (actor_id, operation_id) DO NOTHING RETURNING` with canonical SHA-256 request fingerprint (proof token hashed, never stored raw) |
| **Independent reconciliation** | `Q1–Q6` executed on a single read-only `REPEATABLE_READ` snapshot and persisted to `reconciliation_runs` |

---

## Quick Start

Full prerequisites (Docker Desktop + WSL2, optional Node.js / JDK 21) and detailed troubleshooting are in [SETUP.md](SETUP.md) and [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

```bash
# 1. Create local env file and replace all CHANGE_ME_* values with random secrets
cp infrastructure/.env.example infrastructure/.env
chmod 600 infrastructure/.env

# 2. Start the three-node YugabyteDB cluster (RF=3)
lab=(docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml)
"${lab[@]}" up -d --wait yb1 yb2 yb3

# 3. Configure placement/roles, run Flyway migrations, apply runtime grants, and seed fixture wallets
bash infrastructure/scripts/bootstrap-cluster.sh
EXPECTED_CONTEXT="$(docker context show)" bash chaos/verify-cluster.sh
"${lab[@]}" run --rm --build migrate
bash infrastructure/scripts/apply-grants.sh
"${lab[@]}" run --rm seed

# 4. Build and launch API + Web UI
"${lab[@]}" up -d --build --wait api web
```

Default loopback endpoints (override with `WEB_HOST_PORT` / `API_HOST_PORT` in `infrastructure/.env`):
- **Web UI:** `http://127.0.0.1:3000` (open Client, Worker, and Admin in separate browser profiles)
- **API / OpenAPI:** `http://127.0.0.1:8080` · `/swagger-ui.html`
- **Optional Monitoring:** `"${lab[@]}" --profile monitoring up -d prometheus grafana` (Prometheus `:9090`, Grafana `:3001`)

---

## Verification Snapshot

| Check | Status | Summary |
|---|---|---|
| Three-node YugabyteDB (`RF=3`) | Verified | All 3 nodes healthy (`z1`/`z2`/`z3`), identical cross-node reads, `sg_app` negative grant tests passed |
| Backend unit tests (`mvn package`) | Verified | `31/31` JUnit 5 tests passed in Docker; `16` OpenAPI routes match `API_SPECIFICATION.md` |
| Frontend checks | Verified | `typecheck`, `lint`, `9/9` Vitest tests, Next.js 16 standalone build, `1440×900` & `390×844` visual checks |
| End-to-end `Market delivery` flow | Verified | `T01–T03`, `T05`, `T08`, `T09`, `T15` passed via proxy; `Q1–Q6 = 0` |
| Post-commit response drop (`T06`) | Verified | `ChaosHook` drop + `10×` concurrent replay + worker dispute passed (`live-4`, `CHAOS_ENABLED` reset to `false`) |
| Single-node `yb3` `SIGKILL` | Verified (safe) | Trial 2 returned zero `401`/`500`, honest `503 UNKNOWN_OUTCOME`, and `Q1–Q6 = 0` through outage and recovery |
| Full `100`-way `T04`, barrier `T10`, `T11` quorum loss, host IT, `T14` Playwright, `T16` k6 | Pending | Scripts and test classes are included; see [TEST_RESULTS.md](TEST_RESULTS.md) |

---

## Repository Layout

| Path | Contents |
|---|---|
| `backend/` | Java 21 + Spring Boot 3.5.16 modular monolith, Flyway SQL (`V1`, `V2`), `migrate`/`seed` jobs, unit & Testcontainers IT tests, Dockerfile |
| `frontend/` | Next.js 16 App Router, scroll-storytelling landing page with sign-in, same-origin `/api/v1` proxy, QR display/scanner, IndexedDB pending store, Vitest & Playwright specs |
| `infrastructure/` | Docker Compose (`splitgrid-lab`), `.env.example`, role/grant SQL, bootstrap scripts, optional Prometheus & Grafana configs |
| `chaos/` | Guarded WSL2 verification and fault-injection scripts (`verify-cluster.sh`, `interrupt-m2.sh`, `t11-quorum-loss.sh`, `restore-cluster.sh`) |
| `benchmarks/` | Optional bounded k6 load test (`load-test.js`) |

## Documentation Index

| Document | Purpose |
|---|---|
| [SETUP.md](SETUP.md) · [TROUBLESHOOTING.md](TROUBLESHOOTING.md) | Step-by-step installation, startup, and recovery guide |
| [DEMO_SCRIPT.md](DEMO_SCRIPT.md) | Live demo walkthrough and judging script |
| [PRD.md](PRD.md) · [IMPLEMENTATION_ROADMAP.md](IMPLEMENTATION_ROADMAP.md) | Product requirements, priorities, and scope |
| [ARCHITECTURE.md](ARCHITECTURE.md) · [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md) | Locking order, retries, invariants `I1–I7`, and schema design |
| [API_SPECIFICATION.md](API_SPECIFICATION.md) · [SECURITY.md](SECURITY.md) | Wire contracts, error codes, auth model, and QR proof lifecycle |
| [TEST_PLAN.md](TEST_PLAN.md) · [TEST_RESULTS.md](TEST_RESULTS.md) | Acceptance scenarios, executed trials, and remaining coverage |
| [DECISIONS.md](DECISIONS.md) · [KNOWN_ISSUES.md](KNOWN_ISSUES.md) · [DEPENDENCIES.md](DEPENDENCIES.md) | Architecture decisions, caveats, and pinned dependency versions |
| [FINAL_REPORT.md](FINAL_REPORT.md) · [CHANGELOG.md](CHANGELOG.md) · [AGENTS.md](AGENTS.md) | Readiness summary, release history, and contributor guidelines |

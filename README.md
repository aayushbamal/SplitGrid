<div align="center">

<br />

<picture>
  <source media="(prefers-color-scheme: light)" srcset="assets/splitgrid-lockup-light.svg" />
  <source media="(prefers-color-scheme: dark)" srcset="assets/splitgrid-lockup-dark.svg" />
  <img src="assets/splitgrid-lockup-dark.svg" alt="SplitGrid — Money moves once." width="380" />
</picture>

<br />

<br />

![Java 21](https://img.shields.io/badge/Java-21-0A684E?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5-0A684E?style=flat-square&logo=springboot&logoColor=white)
![Next.js](https://img.shields.io/badge/Next.js-16-1E293B?style=flat-square&logo=nextdotjs&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-5-1D4ED8?style=flat-square&logo=typescript&logoColor=white)
![YugabyteDB](https://img.shields.io/badge/YugabyteDB-RF%3D3-1D4ED8?style=flat-square&logo=yugabytedb&logoColor=white)
![Docker Compose](https://img.shields.io/badge/Docker_Compose-Lab-1E293B?style=flat-square&logo=docker&logoColor=white)

**Pay for work only as it's delivered — without trusting a single "Pay Now" click or worrying about double charges when the internet drops.**

[How It Works](#how-it-works) · [Architecture](#system-architecture) · [Quick Start](#quick-start) · [Docs](#documentation)

</div>

---

> [!IMPORTANT]
> **Local hackathon prototype — Simulated INR only.** No real banks, no real money, and no external payment gateways are connected. All balances and transactions live inside your own local Docker database.

## What Problem Does SplitGrid Solve?

Imagine a restaurant ordering ₹10,000 of supplies split across 3 deliveries:

1. **Who goes first?** If the client pays upfront, the worker might not deliver. If the worker delivers first, the client might not pay.
2. **What if the internet drops mid-payment?** The payment goes through, the confirmation never comes back, the client taps **Pay** again — and accidentally pays **twice**.
3. **What if one batch arrives damaged?** Without per-milestone tracking, one bad delivery freezes the entire deal.

SplitGrid keeps the full amount locked in **escrow** before work starts, releases each milestone only after a **120-second one-time QR handover**, and guarantees every payment goes through **exactly once** — even during timeouts or a database server crash.

### The Double-Charge Problem vs. SplitGrid

```mermaid
flowchart LR
    classDef bad fill:#31161c,stroke:#f87171,color:#fee2e2,stroke-width:1.5px
    classDef warn fill:#302310,stroke:#fbbf24,color:#fef3c7,stroke-width:1.5px

    P1["Client pays ₹4,000"]:::warn --> P2["Payment succeeds"]:::warn
    P2 -.->|"Internet drops"| P3["Timeout shown"]:::bad
    P3 --> P4["Client retries"]:::bad
    P4 --> P5["Paid twice (₹8,000)"]:::bad
```

```mermaid
flowchart LR
    classDef ok fill:#0a2e25,stroke:#34d399,color:#ecfdf5,stroke-width:1.5px
    classDef info fill:#102542,stroke:#60a5fa,color:#eff6ff,stroke-width:1.5px
    classDef warn fill:#302310,stroke:#fbbf24,color:#fef3c7,stroke-width:1.5px

    S1["Confirm with Request ID"]:::info --> S2["Saved once in DB"]:::ok
    S2 -.->|"Internet drops (503)"| S3["Pending — keep same ID"]:::warn
    S3 --> S4["Retry with same ID"]:::info
    S4 --> S5["Original receipt returned (₹4,000)"]:::ok
```

| Everyday Scenario | Without SplitGrid | With SplitGrid |
|---|---|---|
| Worker delivers, client stalls | Chasing payment | Full amount is already locked in escrow |
| Phone loses signal mid-payment | Guess whether to retry | Safe retry replays the original receipt once |
| Someone reuses an old QR screenshot | Could trick a payout | Expired (`120s`) or already-used codes are rejected |
| One delivery batch is missing items | Whole payment gets stuck | Only that milestone freezes for Admin review |
| One database node crashes | App downtime or lost data | 3 replicated nodes keep data safe with zero corruption |

---

## How It Works

SplitGrid turns a milestone deal into four simple steps — think of the QR code like a **delivery OTP** that releases locked escrow money when both sides confirm.

```mermaid
sequenceDiagram
    actor C as Client
    actor W as Worker
    actor A as Admin
    participant App as SplitGrid App
    participant DB as Database (3 nodes)

    C->>App: 1. Create contract with milestones
    W->>App: 2. Accept terms
    C->>App: 3. Fund full amount into escrow
    App->>DB: Lock funds (Client → Escrow)

    W->>App: 4. Submit batch + generate 120s QR code
    W-->>C: Show QR at delivery handover
    C->>App: 5. Scan or paste QR, review amount & click Confirm

    alt Normal handover
        App->>DB: Burn QR + pay worker (one transaction)
        App-->>C: Receipt — Paid once
    else Connection drops mid-reply
        App--xC: Unknown outcome (keep same Request ID)
        C->>App: Check status / retry with same ID
        App-->>C: Same receipt — never charged twice
    end

    opt Something went wrong with a batch
        C->>App: Open dispute (freeze only that milestone)
        A->>App: Review & decide Refund or Release
        App->>DB: Move held amount & record decision
    end
```

### Milestone Lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: Contract created
    PENDING --> SUBMITTED: Worker marks delivered
    SUBMITTED --> RELEASED: Client confirms 120s QR
    SUBMITTED --> DISPUTED: Party reports an issue
    DISPUTED --> RELEASED: Admin releases to worker
    DISPUTED --> REFUNDED: Admin refunds to client
    RELEASED --> [*]
    REFUNDED --> [*]
```

---

## System Architecture

SplitGrid stays intentionally simple: **one backend service**, **one web app**, and **one 3-node database**. No microservices, message brokers, or blockchain overhead.

```mermaid
flowchart TD
    classDef ui fill:#1e293b,stroke:#94a3b8,color:#f8fafc,stroke-width:1.5px
    classDef web fill:#102542,stroke:#60a5fa,color:#eff6ff,stroke-width:1.5px
    classDef api fill:#0a2e25,stroke:#34d399,color:#ecfdf5,stroke-width:1.5px
    classDef db fill:#172554,stroke:#60a5fa,color:#e0f2fe,stroke-width:1.5px
    classDef mon fill:#302310,stroke:#fbbf24,color:#fef3c7,stroke-width:1.5px

    subgraph Users["1. Users (Separate Browser Profiles)"]
        C["Client Dashboard"]:::ui
        W["Worker Dashboard & QR"]:::ui
        A["Admin Disputes & Health"]:::ui
    end

    subgraph Frontend["2. Next.js Web App"]
        P["Same-origin API Proxy & Security Headers"]:::web
    end

    subgraph Backend["3. Spring Boot API"]
        AUTH["Login & Role Checks (JWT)"]:::api
        SAFE["Safe Retry Engine (Idempotency)"]:::api
        LED["Double-Entry Ledger"]:::api
        QR["QR Proof Service (120s TTL)"]:::api
        DISP["Dispute & Triage Service"]:::api
        CHECK["Reconciliation Checks"]:::api
        AUTH --> SAFE
        SAFE --> LED
        SAFE --> QR
        SAFE --> DISP
    end

    subgraph Database["4. YugabyteDB Cluster (3 Replicated Nodes)"]
        N1["Node 1 (Zone 1)"]:::db
        N2["Node 2 (Zone 2)"]:::db
        N3["Node 3 (Zone 3)"]:::db
        N1 <--> N2
        N2 <--> N3
        N1 <--> N3
    end

    subgraph Monitoring["Optional Monitoring"]
        M["Prometheus + Grafana"]:::mon
    end

    C --> P
    W --> P
    A --> P
    P --> AUTH
    LED --> N1
    LED --> N2
    LED --> N3
    CHECK --> N1
    Backend -.->|"/actuator/prometheus"| M
```

### Why These Choices Matter

- **Exact integer money:** Every rupee is stored in **paise** (whole integers) — zero floating-point rounding bugs.
- **Double-entry bookkeeping:** Every transfer debits one account and credits another together, so money is never created or lost.
- **One-time QR codes:** Scanning a code only fills the input — funds move only after the client explicitly clicks **Confirm and release**.
- **Built-in safety walls:** The runtime database user cannot delete transactions, edit past ledger entries, or mint wallet balances directly.

> [!TIP]
> Want the deep database details (`ISOLATION_SERIALIZABLE` retries, lock ordering, `Q1–Q6` SQL checks, and SHA-256 request fingerprinting)? Check [ARCHITECTURE.md](ARCHITECTURE.md) and [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md).

---

## Quick Start

You only need **Docker Desktop** (with WSL2 on Windows). Step-by-step instructions are in [SETUP.md](SETUP.md).

```bash
# 1. Create your local secrets file (replace CHANGE_ME_* values)
cp infrastructure/.env.example infrastructure/.env
chmod 600 infrastructure/.env

# 2. Start the 3-node database
lab=(docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml)
"${lab[@]}" up -d --wait yb1 yb2 yb3

# 3. Configure replication, run migrations, apply permissions & seed demo accounts
bash infrastructure/scripts/bootstrap-cluster.sh
EXPECTED_CONTEXT="$(docker context show)" bash chaos/verify-cluster.sh
"${lab[@]}" run --rm --build migrate
bash infrastructure/scripts/apply-grants.sh
"${lab[@]}" run --rm seed

# 4. Build and start the API + Web App
"${lab[@]}" up -d --build --wait api web
```

Open **`http://127.0.0.1:3000`** *(tip: use separate browser profiles for Client, Worker, and Admin).*
- **API Docs (Swagger):** `http://127.0.0.1:8080/swagger-ui.html`
- **Optional Monitoring:** `"${lab[@]}" --profile monitoring up -d prometheus grafana` (Prometheus `:9090`, Grafana `:3001`)

---

## What's Been Tested

| Area | Status | Result |
|---|---|---|
| 3-node database cluster | ![Pass](https://img.shields.io/badge/Verified-0A684E?style=flat-square) | All 3 nodes healthy, identical reads, restricted runtime permissions tested |
| Backend unit tests | ![Pass](https://img.shields.io/badge/31%2F31_Passed-0A684E?style=flat-square) | Compiled and verified in Docker; all `16` API routes match spec |
| Frontend checks & UI | ![Pass](https://img.shields.io/badge/9%2F9_Passed-0A684E?style=flat-square) | Lint, typecheck, build, and desktop/mobile layouts clean |
| Full payment & dispute flow | ![Pass](https://img.shields.io/badge/Verified-0A684E?style=flat-square) | End-to-end escrow, QR rotation, replay, dispute freeze & refund (`0` ledger errors) |
| Dropped-response crash test | ![Pass](https://img.shields.io/badge/Verified-0A684E?style=flat-square) | `10×` concurrent retries returned 1 unique payout |
| Killing a live database node | ![Pass](https://img.shields.io/badge/Safe-1D4ED8?style=flat-square) | Honest `503` during failover, zero corruption, recovered cleanly |
| High-scale stress & quorum scripts | ![Pending](https://img.shields.io/badge/Pending-92400E?style=flat-square) | `100`-way race, barrier script, quorum loss, full Playwright E2E, k6 ([TEST_RESULTS.md](TEST_RESULTS.md)) |

---

## Project Layout

| Folder | What's Inside |
|---|---|
| `backend/` | Spring Boot API, migrations, demo seed job, unit & integration tests |
| `frontend/` | Next.js web app, landing page with sign-in, QR generator/scanner, recovery UI |
| `infrastructure/` | Docker Compose setup, `.env.example`, DB roles/grants SQL, monitoring config |
| `chaos/` | Safe local scripts to verify cluster health and test node outages |
| `benchmarks/` | Optional k6 load test script |

## Documentation

> [!NOTE]
> New to the project? Start with [SETUP.md](SETUP.md) and [DEMO_SCRIPT.md](DEMO_SCRIPT.md). Diving deeper? Open the specs below.

| Doc | About |
|---|---|
| [SETUP.md](SETUP.md) · [TROUBLESHOOTING.md](TROUBLESHOOTING.md) | Installation, startup commands, and common fixes |
| [DEMO_SCRIPT.md](DEMO_SCRIPT.md) | Walkthrough script for live demos |
| [ARCHITECTURE.md](ARCHITECTURE.md) · [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md) | Locking, retries, invariants, and table schema |
| [API_SPECIFICATION.md](API_SPECIFICATION.md) · [SECURITY.md](SECURITY.md) | Endpoints, error codes, auth, and QR security rules |
| [TEST_PLAN.md](TEST_PLAN.md) · [TEST_RESULTS.md](TEST_RESULTS.md) | Test scenarios, recorded trials, and remaining runs |
| [DECISIONS.md](DECISIONS.md) · [KNOWN_ISSUES.md](KNOWN_ISSUES.md) · [FINAL_REPORT.md](FINAL_REPORT.md) | Design decisions, known caveats, and readiness summary |
| [CHANGELOG.md](CHANGELOG.md) · [DEPENDENCIES.md](DEPENDENCIES.md) · [AGENTS.md](AGENTS.md) | Release notes, pinned versions, and contributor guidelines |

# SplitGrid — Implementation Checklist (TASKS.md)

Last updated: 2026-12-28

## Legend
- `[x]` Implemented & verified
- `[~]` Implemented in source; full automated/live scenario verification still pending
- `[ ]` Planned / unexecuted test scenario
- Priority: **P0** (Mandatory MVP), **P1** (Important secondary), **P2** (Optional)

## Phase 0 — Requirements & Environment Setup
- [x] **P0** Reviewed all 9 design/specification documents (`PRD.md`, `ARCHITECTURE.md`, `DATABASE_SCHEMA.md`, `API_SPECIFICATION.md`, `SECURITY.md`, `TEST_PLAN.md`, `IMPLEMENTATION_ROADMAP.md`, `DEMO_SCRIPT.md`, `AGENTS.md`).
- [x] **P0** Pinned compatible versions (`Spring Boot 3.5.16`, `jdbc-yugabytedb 42.7.3-yb-7`, `springdoc 2.8.17`, `bcprov-jdk18on 1.87`, `zxing 3.6.0`, `yugabytedb/yugabyte:2024.2.12.0-b74`, `Next.js 16.5.3`, `React 19.3.1`, `Tailwind 4.3.5`).
- [x] **P0** Created project documentation and tracking logs.
- [x] **P0** Configured WSL2 Ubuntu + Docker Desktop and validated `docker compose config --quiet`.

## Phase 1 — Project Initialization
- [x] **P0** Initialized `.gitignore`, `.editorconfig`, and repository layout (`backend/`, `frontend/`, `infrastructure/`, `chaos/`, `benchmarks/`).
- [x] **P0** Configured Java 21 + Spring Boot 3.5.16 `backend/pom.xml`, Maven wrapper (`mvnw`, `mvnw.cmd`), profiles (`application.yml`, `application-migrate.yml`, `application-seed.yml`), and cached `backend/Dockerfile`.
- [x] **P0** Configured Next.js 16.5.3 + TypeScript + Tailwind v4 `frontend/` with `lint`, `typecheck`, `test`, `build`, `test:e2e`, `package-lock.json`, `.dockerignore`, and `frontend/Dockerfile`.
- [x] **P0** Configured `infrastructure/compose.yaml` (`yb1`, `yb2`, `yb3`, `migrate`, `seed`, `api`, `web`, optional `prometheus` & `grafana`), parameterized host ports, `infrastructure/.env.example`, and monitoring dashboards.

## Phase 2 — Distributed Database
- [x] **P0** Authored and applied `V1__core.sql` matching `DATABASE_SCHEMA.md`.
- [x] **P1** Authored and applied `V2__notifications.sql` (`outbox_events`, `delivered_events`).
- [x] **P0** Authored and applied `00_bootstrap_db_and_roles.sql` (`\gexec` variable interpolation + role-scoped `sg_owner` Flyway compatibility `D-013`) and `01_runtime_grants.sql` (least-privilege `sg_owner`, `sg_setup`, `sg_app`, wallet-insert trigger).
- [x] **P0** Authored and ran `infrastructure/scripts/bootstrap-cluster.sh` and `apply-grants.sh`.
- [x] **P0** Implemented and ran `MigrateCommand` (`sg_owner`) and `SeedCommand` (`sg_setup`, fixed 4 UUIDs, Argon2id hashes, exact `2,000,000` paise total).
- [x] **P0** Deployed & verified 3-node YugabyteDB `RF=3` cluster, cross-node read equality, and negative `sg_app` grant tests.

## Phase 3 — Backend Foundation
- [x] **P0** Strict JSON Jackson config (`FAIL_ON_UNKNOWN_PROPERTIES`, `STRICT_DUPLICATE_DETECTION`, strict integer & boolean deserializers).
- [x] **P0** `RequestFilter`: `X-Request-Id` per attempt, `Cache-Control: no-store`, 32 KiB body cap, sanitized logging.
- [x] **P0** `SecurityConfig`: Argon2id (`bcprov-jdk18on`), HS256 JWT (`splitgrid-lab`/`splitgrid-api`, 15m TTL, `OctetSequenceKey` with `kid` + `alg` allowlist, DB enabled/role check with 3× retry → `503 RETRY_LATER`), CORS disabled, custom 401/403 JSON handlers.
- [x] **P0** `RateLimiterService`: login 5/min, proof 20/min, financial 120/min, configurable overrides, `Retry-After`.
- [x] **P0** `GlobalExceptionHandler` covering `API_SPECIFICATION.md` error codes + OpenAPI 3 / Swagger (`16` verified paths).
- [x] **P0** `@Profile("!migrate & !seed")` isolation on runtime DB/web beans.

## Phase 4 — Financial Core
- [x] **P0** `MoneyUtils` (checked integer paise math) & `RequestFingerprint` (canonical SHA-256, token digest only).
- [x] **P0** `SqlErrorClassifier` (chained `SQLException` classification for `40001`, `40P01`, `23505`, `08*`, pool timeout).
- [x] **P0** Non-transactional `CommandRunner` (`ISOLATION_SERIALIZABLE`, claim-first `ON CONFLICT DO NOTHING RETURNING`, replay before state checks, 4 attempts, 8s budget, full-jitter backoff, strong-read recovery).
- [x] **P0** `LedgerService`: sorted separate account locks, guarded debit `WHERE balance_minor >= :amount`, balanced 2-entry postings, optional outbox insert, audit logs.
- [x] **P0** `ContractService` & `ContractController`: create, list (cursor pagination), get (C/W/linked A), accept, fund, submit, auto-close.
- [x] **P0** `OperationService` & `OperationController`: actor-scoped strong read `GET /operations/{id}`.
- [x] **P0** `TransactionQueryService` & `TransactionController`: role-scoped cursor pagination `GET /transactions`.
- [x] **P0** `ReconciliationService`: single `REPEATABLE_READ` read-only snapshot executing `Q1–Q6`, persists `reconciliation_runs`, scheduled 5s task.

## Phase 5 — Delivery, Dispute & Observability
- [x] **P0** `ProofTokenService`, `QrCodeHelper` (ZXing), `ProofService`, `ProofController`: 32B base64url 43-char token, SHA-256 digest, DB `clock_timestamp() + 120s`, rotation, `SUBMITTED`-before-proof check, atomic consumption CTE.
- [x] **P0** `DisputeEnums`, `DisputeService`, `DisputeController`: open (revoke unused proof, deterministic `DELIVERY`/`GENERAL` queue), list, resolve (`RELEASE`/`REFUND` + note + auto-close, M2 barrier bypassed on admin resolution).
- [x] **P0** `EndpointProbeService`, `CommandMetrics`, `AdminController`: direct per-host TCP probes (`yb1`, `yb2`, `yb3`), Prometheus gauges/counters/timer, `/api/v1/admin/metrics`, `/api/v1/admin/reconciliation`.
- [x] **P1** `OutboxWorker`: `FOR UPDATE SKIP LOCKED`, idempotent `delivered_events` insert, failure backoff recorded via `AtomicReference<DueEvent>` up to 60s and 5-attempt flag.
- [x] **P0** `ChaosHook`: gated by `CHAOS_ENABLED=false` default, one-shot M2 pre-commit barrier + one-shot post-commit response-loss hook (live-verified post-commit drop in `live-4`).

## Phase 6 — Frontend Development
- [x] **P0** Same-origin `/api/v1/[...path]` proxy route handler (security & offline/traversal behavior verified).
- [x] **P0** Restrictive CSP & security headers in `next.config.ts`.
- [x] **P0** Design system (`globals.css`, `AppShell`, `StatusBadge`, `ConfirmDialog`, `PendingRecoveryBanner`, `Simulated INR · No real funds` bar).
- [x] **P0** In-memory `AuthProvider` (`useSyncExternalStore` for `navigator.onLine`, zero persistent JWT storage).
- [x] **P0** Seamless scroll-storytelling landing page with embedded frosted sign-in (`LoginView.tsx`, `ProblemTheater.tsx`, `SolutionTheater.tsx`, 4-edge feathered studio artworks, theme-aware header, docked conservation strip).
- [x] **P1** Actor-partitioned IndexedDB pending operation reference store (`pendingStore.ts`, no proof tokens, 24h expiry, cleared on sign-out).
- [x] **P0** Complete routes: `/`, `/contracts/new`, `/contracts/[id]`, `/transactions`, `/reliability`, `/recovery`.
- [x] **P0** Local QR rendering (`qrcode` `<canvas>`) + optional camera scanner (`html5-qrcode`, explicit click, stops tracks) + paste fallback + 2-step confirmation dialog.
- [x] **P0** Responsive visual checks across desktop (`1440×900`) and mobile (`390×844`) with zero horizontal overflow, zero console/network errors, and fixed unauthenticated guard card layout in `AppShell.tsx`.

## Phase 7 — Tests, Chaos Scripts & Benchmarks
- [x] **P0** 8 JUnit 5 unit test classes (`31/31` passed during Docker Maven build).
- [~] **P0** `SplitGridIntegrationIT.java` (Testcontainers YugabyteDB import fixed; full suite execution requires JDK 21 + Maven on host or Docker socket).
- [x] **P0** Frontend Vitest unit tests (3 files, `9/9` passed).
- [~] **P0** Frontend Playwright E2E spec (`frontend/e2e/splitgrid.spec.ts` — full multi-profile browser run pending).
- [x] **P0** Guarded chaos scripts (`chaos/lib.sh`, `verify-cluster.sh`, `interrupt-m2.sh`, `t11-quorum-loss.sh`, `restore-cluster.sh`) — all passed `bash -n`.
- [~] **P1** `benchmarks/load-test.js` (k6 bounded load test authored; execution pending).

## Phase 8 — Documentation & Remaining Scenarios
- [x] **P0** `README.md`, `SETUP.md`, `TROUBLESHOOTING.md`, and `FINAL_REPORT.md` finalized and up to date.
- [x] **P0** Live `Market delivery` E2E (`T01–T03`, `T05`, `T08`, `T09`, `T15`), `ChaosHook` post-commit drop + `10×` concurrent replay (`live-4`), and two direct `yb3` `SIGKILL` recovery trials (`live-2`, `live-3`) recorded in `TEST_RESULTS.md`.
- [ ] **P0** Run full 100-way concurrent `T04`, barrier-synchronized `chaos/interrupt-m2.sh` (`T10`), and 2-of-3 quorum loss `chaos/t11-quorum-loss.sh` (`T11`).
- [ ] **P1** Run live Playwright E2E (`T14` reload/IndexedDB) and optional k6 load test (`T16`).

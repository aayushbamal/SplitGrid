# SplitGrid — Development Progress (PROGRESS.md)

Last updated: 2026-12-28

## Current Status
**Core MVP Implemented & Live-Verified on Three-Node YugabyteDB (`RF=3`) — Remaining Stress & Chaos Scenarios Pending**

## Completed Milestones
- **Phase 0 — Design & Setup:** Reviewed all specifications, pinned compatible dependency versions, and set up project tracking documents.
- **Phase 1 — Project Initialization:** Added `.gitignore`, `.editorconfig`, `infrastructure/compose.yaml` (with parameterized `API_HOST_PORT`/`WEB_HOST_PORT`), `.env.example`, Dockerfiles (with BuildKit `.m2` cache and `frontend/.dockerignore`), Prometheus/Grafana monitoring profile, Maven wrapper, and Next.js 16.5.3 + Tailwind CSS v4 frontend.
- **Phase 2 — Distributed Database (`RF=3`):** Authored `V1__core.sql`, `V2__notifications.sql`, `00_bootstrap_db_and_roles.sql` (`\gexec` variable interpolation + role-scoped `sg_owner` Flyway compatibility `D-013`), `01_runtime_grants.sql` (least-privilege grants + `enforce_runtime_account_insert()` trigger), `bootstrap-cluster.sh`, `apply-grants.sh`, `MigrateCommand`, and `SeedCommand`. Verified live against 3-node YugabyteDB `2024.2.12.0-b74`.
- **Phase 3–5 — Backend (68 Java files: 59 main, 9 test):** Implemented strict Jackson deserialization, `RequestFilter`, `SecurityConfig` (HS256 + `kid` via `OctetSequenceKey`, Argon2id, DB role check with 3× retry → `503 RETRY_LATER`), `RateLimiterService`, `GlobalExceptionHandler`, `MoneyUtils`, `RequestFingerprint`, `SqlErrorClassifier`, `CommandRunner` (serializable, claim-first, 4 attempts, jitter, 8s deadline, strong-read recovery), `LedgerService`, `ContractService`, `ProofService` (ZXing helper + single `clock_timestamp()` consume CTE), `DisputeService` (deterministic queue triage), `ReconciliationService` (`Q1–Q6`), `EndpointProbeService`, `OutboxWorker`, lab-only `ChaosHook`, `AdminController`, and `@Profile("!migrate & !seed")` isolation. Verified compilation + `31/31` JUnit 5 unit tests in Docker.
- **Phase 6 — Frontend (Next.js 16.5.3 / React 19.3.1):** Implemented same-origin `/api/v1/[...path]` proxy, CSP & security headers, in-memory `AuthProvider`, IndexedDB pending operation store, all 6 routes (`/`, `/contracts/new`, `/contracts/[id]`, `/transactions`, `/reliability`, `/recovery`), local QR rendering (`qrcode`), optional camera scan (`html5-qrcode`) + paste fallback, 2-step confirmation dialog, Recharts reconciliation chart, read-only Chaos Lab WSL2 operator guide, and the seamless scroll-storytelling landing page with embedded frosted sign-in.
- **Phase 7 — Live Verification & Docs:**
  - Verified frontend `typecheck`, `lint`, `test` (`9/9` Vitest), and `next build` (`0` errors).
  - Verified live `Market delivery` end-to-end flow (`T01–T03`, `T05`, `T08`, `T09`, `T15`), `sg_app` negative DB grant checks, cross-node RF=3 read equality (`yb1`/`yb2`/`yb3`), OpenAPI route parity (`16` paths), `ChaosHook` post-commit drop + `10×` concurrent replay + worker dispute (`live-4`), and two direct `yb3` `SIGKILL` recovery trials (`live-2`, `live-3`).
  - Verified landing page layout and responsive behavior across desktop (`1440×900`) and mobile (`390×844`) with zero horizontal overflow, zero console/network errors, and HTTP `200` on all 3 artworks.
  - Verified `bash -n` syntax on all 8 shell scripts, XML/JSON manifests, and HTTP security headers/proxy failure semantics.
  - Completed `README.md`, `SETUP.md`, `TROUBLESHOOTING.md`, and `FINAL_REPORT.md`.

## Remaining Verification Items
See [TEST_RESULTS.md](TEST_RESULTS.md) for exact details:
1. Full 100-way concurrent `T04` race test.
2. Barrier-synchronized `chaos/interrupt-m2.sh` (`T10`) and 2-of-3 quorum loss `chaos/t11-quorum-loss.sh` (`T11`).
3. Host-side Testcontainers `mvn verify -Pintegration` (`T07` & `T13` fault injection).
4. Live multi-profile Playwright E2E (`T14` reload/IndexedDB) and optional k6 load test (`T16`).

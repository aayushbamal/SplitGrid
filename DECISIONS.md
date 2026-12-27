# SplitGrid — Architectural Decisions (DECISIONS.md)

Last updated: 2026-12-27

## D-001: Preserve Agreed Modular Monolith & Stack
- **Decision:** Implement Java 21 + Spring Boot 3.5.16 + Spring JDBC/HikariCP + YugabyteDB Smart JDBC (`42.7.3-yb-7`) + Next.js App Router (TypeScript, Tailwind CSS v4) + 3-node YugabyteDB (`RF=3`) Docker Compose topology. No microservices, Kafka, blockchain, or Kubernetes.
- **Justification:** Explicitly mandated by `ARCHITECTURE.md` and `IMPLEMENTATION_ROADMAP.md`. Keeps all financial mutations inside one local `ISOLATION_SERIALIZABLE` JDBC transaction per command.

## D-002: Flyway Migration Separation & Boot Validation
- **Decision:** Use `flyway-core` + `flyway-database-postgresql` (Spring Boot 3.5.16 BOM-managed Flyway 11.x) with `org.postgresql.Driver` (`jdbc:postgresql://...`) inside a dedicated one-shot `migrate` Spring profile/command (`MigrateCommand`), rather than running `flyway.migrate()` inside the serving `api` container. Disable auto-migration on the `api` server (`spring.flyway.enabled=false`) and execute `Flyway.validate()` on boot using the PostgreSQL driver URL (or configured `VALIDATION_JDBC_URL`), falling back gracefully only when explicitly disabled in unit tests.
- **Justification:** `DATABASE_SCHEMA.md` mandates running migrations once under the owner role before boot, validating history on every boot, keeping runtime user `sg_app` without DDL rights, and testing Flyway's JDBC URL separately from `jdbc:yugabytedb://`. Note: YugabyteDB executes DDL in implicit distributed transactions, so migrations are split cleanly into `V1__core.sql` and `V2__notifications.sql`.

## D-003: Least-Privilege Database Roles & Wallet-Insert Trigger
- **Decision:** Maintain three distinct database roles: `sg_owner` (database/schema owner, runs Flyway & grants), `sg_setup` (runs one-shot `SeedCommand` creating seeded users + opening wallets), and `sg_app` (runtime API role). Grant column-specific `UPDATE` privileges only, zero `DELETE`, zero `DDL`, and zero `UPDATE` on `ledger_transactions`, `ledger_entries`, `audit_logs`, `reconciliation_runs`, `delivered_events`, and `users`. Install a `BEFORE INSERT` trigger on `accounts` preventing `sg_app` from inserting `kind = 'WALLET'` rows (only `ESCROW` with `opening_minor = 0` is permitted at runtime).
- **Justification:** Directly enforces `SECURITY.md` runtime DB restrictions in the database engine itself, not just application code.

## D-004: Strict Wire Validation & Request Fingerprinting
- **Decision:** Enforce `FAIL_ON_UNKNOWN_PROPERTIES`, `STRICT_DUPLICATE_DETECTION`, custom strict integer deserializer rejecting floats/booleans/strings/exponents for `Long` paise fields, `32 KiB` body limit filter, `X-Request-Id` generation/echo per attempt, `Cache-Control: no-store`, and `Idempotency-Key` UUID v4 validation on every K-marked POST route. Compute SHA-256 request fingerprints from canonical method, concrete path, and normalized typed fields (replacing raw QR token with its SHA-256 digest; never hashing Bearer credentials).
- **Justification:** Prevents parser-differential attacks, key reuse ambiguity, float rounding, and secret leakage (`API_SPECIFICATION.md`, `ARCHITECTURE.md`, `SECURITY.md`).

## D-005: Non-Transactional Command Runner with Explicit Serializable Retry Loop
- **Decision:** Execute every K-marked command via `CommandRunner`, which holds NO outer transaction. Each attempt creates a fresh `TransactionTemplate` configured with `ISOLATION_SERIALIZABLE`, `PROPAGATION_REQUIRES_NEW` (actually `PROPAGATION_REQUIRED` with no outer tx), bounded JDBC connection/query timeouts against an 8-second total deadline, and up to 4 total attempts with full jitter backoff (`50ms`, `100ms`, `200ms`). Inspect the full `SQLException` chain for `40001`, `40P01`, `23505` (classified by constraint name: `pk_idempotency_keys`/`idempotency_keys_pkey`, `uq_funding`, `uq_settlement`, `disputes_milestone_id_key`, etc.), and uncertain commit/transport exceptions.
- **Justification:** Prevents swallowed commit exceptions, nested commits, sleeping while holding locks, and duplicate settlement (`ARCHITECTURE.md`).

## D-006: Symmetric HS256 JWT with Server-Side DB User Check
- **Decision:** Use `NimbusJwtEncoder`/`NimbusJwtDecoder` with HS256 (minimum 256-bit key loaded from `JWT_SIGNING_KEY` env/secret, fixed `kid`), issuer `splitgrid-lab`, audience `splitgrid-api`, 15-minute TTL, strict algorithm allowlist (`HS256` only), 30s max clock skew, and a per-request DB lookup verifying `users.enabled = true` and loading the authoritative `role` server-side. Store JWTs strictly in React memory (never `localStorage`/`sessionStorage`/cookies).
- **Justification:** Satisfies `SECURITY.md` with zero ambient cookie CSRF risk and immediate revocation on disabled users.

## D-007: Next.js Same-Origin API Proxy Route Handler
- **Decision:** Implement `frontend/src/app/api/v1/[...path]/route.ts` as the same-origin proxy to server-only `API_UPSTREAM` (default `http://api:8080` in Compose, `http://127.0.0.1:8080` locally). Sanitize path segments strictly against traversal/SSRF, forward only allowlisted headers (`Authorization`, `Content-Type`, `Idempotency-Key`, `X-Request-Id`), pass through `Idempotency-Replayed`, `Retry-After`, `X-Request-Id`, force `Cache-Control: no-store`, and apply a 15s upstream timeout returning `503 UNKNOWN_OUTCOME` (with `operationId` echoed from `Idempotency-Key` on POST) if the upstream disconnects mid-request.
- **Justification:** Keeps `API_UPSTREAM` out of browser bundles, avoids CORS, guarantees exact recovery semantics when responses drop, and matches `ARCHITECTURE.md` & `SECURITY.md`.

## D-008: Local Client-Side QR Generation & Camera-Optional Scanning
- **Decision:** Return raw 43-char base64url token only from `POST /milestones/{id}/proof/qr` (stored in browser memory only, never persisted to IndexedDB/localStorage/URLs/logs). Render the QR locally in the browser using `qrcode` (`<canvas>`/`SVG`) so no external QR API receives tokens. Provide `html5-qrcode` camera scanning loaded dynamically client-side only after explicit button click (stopping media tracks immediately after scan/close/unmount) alongside a first-class camera-free paste input. Also include `com.google.zxing` (`core` + `javase` 3.6.0) on the backend for QR encoding/decoding verification utilities and tests.
- **Justification:** Strictly complies with `SECURITY.md`, `PRD.md`, and `IMPLEMENTATION_ROADMAP.md`.

## D-009: Honest Chaos Demo UI (No Browser Container Kill Endpoint)
- **Decision:** Provide zero Docker socket mount and zero web endpoint to stop containers. The UI's Chaos Lab screen displays live backend metrics, direct node reachability (`yb1`, `yb2`, `yb3`), reconciliation Q1–Q6 counts, pending operation recovery controls, and copyable guarded WSL2 operator commands (`chaos/interrupt-m2.sh`, `chaos/t11-quorum-loss.sh`).
- **Justification:** Enforces `SECURITY.md` ("no web permission to stop containers", "no arbitrary command endpoint").

## D-010: Reproducible Docker-Based Build & Local Tooling
- **Decision:** Build and unit-test the backend inside Docker (`maven:3.9.9-eclipse-temurin-21` with BuildKit `.m2` caching, sharing one `splitgrid-backend:local` image across `api`, `migrate`, and `seed`) so anyone with Docker Desktop + WSL2 can run the full stack without installing JDK 21 or Maven locally. Host-side JDK 21 + Maven remain optional for direct IDE work and Testcontainers runs (`mvn verify -Pintegration`).
- **Justification:** Reduces onboarding friction while keeping builds pinned, fast, and reproducible across Windows/WSL2/Linux machines.

## D-011: Exact API Route Fidelity (No Unspecified User Enumeration Route)
- **Decision:** Match `API_SPECIFICATION.md` route table verbatim without adding `GET /workers`. The Create Contract form provides an accessible Worker UUID input with a non-secret quick-fill button for the documented demo worker (`00000000-0000-4000-8000-000000000002`, `worker@example.test`).
- **Justification:** Preserves strict OpenAPI/wire-contract parity (`API_SPECIFICATION.md`: "compare all route signatures with this table in CI") and avoids leaking user lists.

## D-012: Spring Boot `yugabytedb` Testcontainers Artifact Naming
- **Decision:** Spring Boot `3.5.16` manages Testcontainers `1.21.x`, where the YugabyteDB module artifact is `org.testcontainers:yugabytedb` (rather than Testcontainers 2.x's `testcontainers-yugabytedb`) and the container class package is `org.testcontainers.containers.YugabyteDBYSQLContainer`. Align all Testcontainers and Flyway versions with the Spring Boot `3.5.16` parent BOM.
- **Justification:** Prevents classpath mismatches and guarantees reproducible Maven builds.

## D-013: Role-Scoped Advisory Lock Compatibility for Flyway on YugabyteDB 2024.2
- **Decision:** Set `ALTER ROLE sg_owner SET yb_silence_advisory_locks_not_supported_error = on;` inside `infrastructure/sql/00_bootstrap_db_and_roles.sql`. Keep it OFF for runtime role `sg_app`.
- **Justification:** Live testing against `yugabytedb/yugabyte:2024.2.12.0-b74` revealed Flyway 11's PostgreSQL module attempts `pg_try_advisory_xact_lock`, which YugabyteDB 2024.2 rejects (`0A000: advisory locks are not yet implemented`). Scoping the setting strictly to the one-shot `sg_owner` migration role keeps the runtime application role unaffected and avoids changing the cluster GFlags.

# SplitGrid — Changelog (CHANGELOG.md)

## [0.2.0] — 2026-12-28
### Added
- Seamless scroll-storytelling landing page (`LoginView.tsx`, `ProblemTheater.tsx`, `SolutionTheater.tsx`, `useScrollProgress.ts`) with embedded frosted sign-in panel, 4-edge feathered architectural sculptures (`hero-escrow.jpg`, `problem-drop.jpg`, `consensus-vault.jpg`), obsidian network-drop chapter, vertical emerald spine with docked sticky conservation strip, and deep-emerald epilogue.
- Parameterized `API_HOST_PORT` and `WEB_HOST_PORT` overrides in `infrastructure/compose.yaml`.
- Added `frontend/.dockerignore` (cuts Docker build context from `~671 MB` to `<60 KB`).
- Live 3-node YugabyteDB `RF=3` verification logs (`live-1` through `live-4`) in `TEST_RESULTS.md`.

### Fixed
- Fixed `SecurityConfig.jwtEncoder` to attach `kid` via `OctetSequenceKey` inside `ImmutableJWKSet` (resolved HS256 login `JwtEncodingException`).
- Hardened `SecurityConfig.convertJwtToPrincipal` (3× retry + `503 RETRY_LATER` instead of `401`/`500` on dead DB sockets) and tightened Hikari/YSQL timeouts (`socketTimeout=2`, `tcpKeepAlive=true`).
- Added `ALTER ROLE sg_owner SET yb_silence_advisory_locks_not_supported_error = on;` in `00_bootstrap_db_and_roles.sql` for Flyway 11 compatibility on YugabyteDB 2024.2 (`D-013`).
- Fixed `SplitGridIntegrationIT.java` container import (`org.testcontainers.containers.YugabyteDBYSQLContainer`).
- Optimized `backend/Dockerfile` by removing `dependency:go-offline`, adding a BuildKit `.m2` cache mount, and sharing `splitgrid-backend:local` across `api`, `migrate`, and `seed`.
- Fixed landing page hero overlap, 4-edge artwork masks, Beat 2 redundant amber dot, theme-aware sticky header over dark chapters, docked conservation strip overlap, epilogue gradient transition, and mobile horizontal overflow / email truncation.
- Updated setup, architecture, test results, and contributor documentation to reflect the live RF=3 cluster and current landing page.

## [0.1.0] — 2026-12-27
### Added
- Full repository layout (`backend/`, `frontend/`, `infrastructure/`, `chaos/`, `benchmarks/`).
- Database layer: `V1__core.sql`, `V2__notifications.sql`, `00_bootstrap_db_and_roles.sql`, `01_runtime_grants.sql` (including `sg_app` wallet-insert prevention trigger), `bootstrap-cluster.sh`, `apply-grants.sh`.
- Backend modular monolith (`59` main Java files): Spring Boot 3.5.16, Java 21, Spring JDBC/HikariCP, YugabyteDB Smart JDBC (`42.7.3-yb-7`), Argon2id + HS256 JWT, strict JSON validation, 32 KiB body cap, rate limiter, non-transactional `CommandRunner`, double-entry `LedgerService`, contract/milestone/proof/dispute services, `Q1–Q6` `ReconciliationService`, `EndpointProbeService`, P1 `OutboxWorker`, lab-only `ChaosHook`, `MigrateCommand`, and `SeedCommand`.
- Frontend (`26` src files): Next.js 16.5.3 App Router, React 19.3.1, Tailwind CSS v4.3.5, same-origin `/api/v1/[...path]` proxy, restrictive CSP headers, in-memory `AuthProvider`, IndexedDB pending ref store, `/`, `/contracts/new`, `/contracts/[id]`, `/transactions`, `/reliability`, `/recovery`, local `qrcode` canvas rendering, optional `html5-qrcode` scanner + paste fallback, Recharts `Q1–Q6` chart, and read-only WSL2 Chaos Lab commands.
- Verification & chaos suite: `8` JUnit 5 unit test classes, `SplitGridIntegrationIT.java`, `3` Vitest suites (`9` tests), Playwright E2E spec, `5` guarded chaos scripts, and k6 `load-test.js`.
- Initial documentation: `README.md`, `SETUP.md`, `TROUBLESHOOTING.md`, `FINAL_REPORT.md`, and project status logs.

### Fixed
- Fixed SQL bootstrap script (`00_bootstrap_db_and_roles.sql`) to use `\gexec` outside dollar-quoting so `ysqlsh -v` password variables interpolate cleanly.
- Fixed `OutboxWorker` failure-recording path to capture the picked event inside an `AtomicReference<DueEvent>`.
- Fixed `DisputeService.resolve()` to pass `milestonePosition = 0` so admin dispute release never triggers the M2 delivery chaos barrier.
- Added `@Profile("!migrate & !seed")` to runtime DB/web beans so one-shot jobs stay isolated from `sg_app` and JWT env vars.
- Enhanced `FlywayValidationConfig` to try fallback probe hosts when the primary validation node is unavailable during API restart.
- Fixed 6 React 19 `react-hooks/set-state-in-effect` ESLint errors and 1 `postcss.config.mjs` anonymous export warning.
- Fixed unauthenticated guard card layout on `/contracts/new`, `/transactions`, `/reliability`, and `/recovery` in `AppShell.tsx`.

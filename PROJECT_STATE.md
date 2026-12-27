# SplitGrid — Project State Snapshot (PROJECT_STATE.md)

Last updated: 2026-12-28

## Local Stack Overview (`splitgrid-lab`)
All 5 Docker Compose services are built and run cleanly together on an isolated bridge network:
- `splitgrid-yb1` (`172.29.0.11`, `local.lab.z1`) — YugabyteDB node 1
- `splitgrid-yb2` (`172.29.0.12`, `local.lab.z2`) — YugabyteDB node 2
- `splitgrid-yb3` (`172.29.0.13`, `local.lab.z3`) — YugabyteDB node 3
- `splitgrid-api` (default `127.0.0.1:8080->8080/tcp`, Smart JDBC `com.yugabyte.Driver`, Flyway validated) — Spring Boot 3.5.16 API
- `splitgrid-web` (default `127.0.0.1:3000->3000/tcp`, Next.js 16.5.3 standalone) — Web UI & same-origin `/api/v1` proxy

*(If ports `3000` or `8080` are already in use on your machine, override `WEB_HOST_PORT` and `API_HOST_PORT` in `infrastructure/.env`.)*

## Reference Verification State
- **Database topology:** 3-node YugabyteDB cluster with `Replication Factor: 3`, Flyway migrations `V1__core.sql` and `V2__notifications.sql`, least-privilege `sg_app` grants, and runtime `WALLET`-insert trigger.
- **Seeded identities:** 4 fixed UUID accounts (`client@example.test`, `worker@example.test`, `admin@example.test`, `other@example.test`) totaling `2,000,000` paise (`₹20,000.00`). Passwords live solely in local gitignored `infrastructure/.env` (`SEED_*_PASSWORD`).
- **Latest reconciliation (`Q1–Q6`):** `0` findings across all 6 checks (`Q1=0` through `Q6=0`).
- **Landing & sign-in page:** Seamless scroll-storytelling layout (hero cubes, obsidian network-drop narrative, emerald spine with docked conservation strip, RF=3 proof spread, and embedded frosted sign-in panel).

## Key Fixes Incorporated
1. Fixed `SplitGridIntegrationIT.java` container import (`org.testcontainers.containers.YugabyteDBYSQLContainer`).
2. Optimized `backend/Dockerfile` with a BuildKit `.m2` cache mount and shared `splitgrid-backend:local` image across `api`, `migrate`, and `seed`.
3. Added `ALTER ROLE sg_owner SET yb_silence_advisory_locks_not_supported_error = on;` in `00_bootstrap_db_and_roles.sql` (`D-013`).
4. Fixed `SecurityConfig.jwtEncoder` to attach `kid` via `OctetSequenceKey` inside `ImmutableJWKSet` for HS256 JWT signing.
5. Hardened `SecurityConfig.convertJwtToPrincipal` (3× retry + `503 RETRY_LATER` instead of `401`/`500` on a dropped DB socket) and tightened Hikari/YSQL timeouts (`socketTimeout=2`, `tcpKeepAlive=true`).
6. Parameterized `API_HOST_PORT` and `WEB_HOST_PORT` in `infrastructure/compose.yaml`.
7. Added 4-edge intersection feather masks, theme-aware sticky header, docked conservation strip, and `overflow-x-clip` mobile fix to the landing page.

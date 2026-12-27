# SplitGrid — Known Issues & Caveats (KNOWN_ISSUES.md)

Last updated: 2026-12-28

## Operational Notes
| ID | Severity | Description | Impact | Mitigation |
|---|---|---|---|---|
| ENV-001 | Low | **Default ports `3000` / `8080` may conflict on shared dev machines.** | `compose.yaml` exposes parameterized `WEB_HOST_PORT` and `API_HOST_PORT` overrides in `infrastructure/.env` (defaults remain `3000` and `8080`). | Set alternate loopback ports (for example `3002` / `8082`) in `infrastructure/.env` if needed. |
| ENV-002 | Medium | **YugabyteDB Smart JDBC reconnect flap on immediate `SIGKILL`.** | During live `yb3` `SIGKILL` Trial 2, `yb-master` had not yet expired `yb3`'s default 60s heartbeat, so `LoadBalanceService` flipped `172.29.0.13` UP/DOWN and writes returned honest `503 UNKNOWN_OUTCOME` (8.3s, zero corruption, zero `401`/`500`) until failover settled. | Optional: add `failed-host-reconnect-delay-secs=15` to `SPRING_DATASOURCE_URL` or tune master `tserver_unresponsive_timeout_ms` for faster live node-kill demos. |
| ENV-003 | Low | **Host-side Testcontainers requires local JDK 21 + Maven.** | Docker builds already run `mvn -B package` and all `31` JUnit 5 unit tests; running `mvn verify -Pintegration` directly on the host requires JDK 21 + Maven. | Install Eclipse Temurin 21 + Maven if running Testcontainers outside Docker. |
| ENV-004 | Low | **`npm.ps1` may be blocked by PowerShell Execution Policy.** | Windows PowerShell 5.1 rejects `npm` script wrappers under restricted policy. | Use `npm.cmd` and `npx.cmd` in PowerShell, or run inside WSL2 / Git Bash. |
| ENV-005 | Low | **Partial remaining `TEST_PLAN.md` scenarios.** | `T06` post-commit drop + `10×` concurrent replay passed (`live-4`), and direct `yb3` `SIGKILL` ran twice (`live-2`, `live-3`). Full 100-way `T04`, `T06` pre-commit kill variant, barrier-synced `chaos/interrupt-m2.sh` (`T10`), `T11` (2-of-3 quorum loss), `T14` live reload E2E, and `T16` (`k6`) are still unexecuted. | Run against isolated `splitgrid-lab` fixtures following `TEST_PLAN.md`. |

## Product & Design Scope Limitations (By Specification)
- Simulated INR only; no bank integrations, real payouts, KYC, public sign-up, fees, partial settlements, or GPS verification.
- Single-machine Docker Compose models process/node failure only; a whole-laptop outage stops the lab.
- `PENDING` milestone auto-cancellation / ghost-worker auto-refund is post-MVP (`PRD.md` scopes disputes to `SUBMITTED` milestones).
- In-memory JWT tokens require re-login after full browser refresh (`SECURITY.md`).
- In-memory counters (`retries`, `replays`, `unknownOutcomes`) reset on API restart; durable ledger rows and receipts remain authoritative.
- No browser endpoint stops Docker containers (`SECURITY.md`); chaos commands are guarded WSL2 operator scripts.
- Pin `YB_IMAGE` to its immutable `@sha256:` digest in `infrastructure/.env` after the first `docker pull` prior to demo freeze.

# SplitGrid | 24-hour implementation roadmap

**v1.0 · Windows 11, Ubuntu on WSL2, Docker Desktop · Three parallel workstreams**

Assume three people for scheduling. A owns Java and ledger correctness, B owns UI and integration, C owns database, independent verification and chaos. One person can take multiple roles. A solo team should use the cut list early. The [PRD](PRD.md) defines the acceptance criteria and [AGENTS.md](AGENTS.md) documents contributor guidelines and verification commands.

## Workstation preflight

In Windows PowerShell check the distro and WSL version. If WSL is absent, use Microsoft's [installation guide](https://learn.microsoft.com/en-us/windows/wsl/install) and install Ubuntu with `wsl --install -d Ubuntu`. Restart if prompted. For an existing setup, keep its data and use the existing WSL2 distro.

```powershell
wsl --status
wsl --list --verbose
```

Enable Docker Desktop's WSL2 engine and integration for that distro. Use one Docker engine. Store the repository in the Linux filesystem, for example `~/src/splitgrid`. Keep the nine Markdown documents at its root. Open the folder with the IDE's WSL support. Run development commands in Ubuntu. The commands below assume Ubuntu Bash, the repository root and a reviewed local Docker context.

```bash
mkdir -p ~/src/splitgrid
cd ~/src/splitgrid
git --version
java -version
mvn -version
node --version
npm --version
docker context show
docker version
docker compose version
docker info --format '{{.NCPU}} CPUs, {{.MemTotal}} bytes'
df -h .
free -h
```

Use JDK 21, Maven with a committed wrapper, a supported Node.js LTS compatible with the chosen Next.js version, npm lockfile, Docker Compose v2 and Git. Install missing tools from their official distributions. On a 16 GB laptop measure memory during the cluster warm-up. Start without Grafana or load generators. Check Docker logs for OOMs before diagnosing consensus failures. Cache approved images and dependencies before an offline venue rehearsal if event rules permit.

## Repository targets to create

```text
backend/              Maven wrapper, Java sources, application configuration
  src/main/resources/db/migration/    V1__core.sql and optional V2__notifications.sql
frontend/             Next.js App Router, TS, npm lockfile, browser tests
infrastructure/       compose.yaml, example.env, metrics configuration
chaos/                guarded node-loss runner, recovery and local test hooks
benchmarks/           k6 scenarios and redacted run summaries
```

Generate the Java project under `com.splitgrid`. Choose a supported Spring Boot release compatible with Java 21. Add Web MVC, Validation, Security, OAuth2 Resource Server with JOSE, JDBC, Actuator, Flyway with PostgreSQL support, the YugabyteDB JDBC driver, PostgreSQL driver for migration if needed, ZXing and JUnit. Use Spring Boot dependency management where available. Add springdoc OpenAPI and Testcontainers with compatible versions. Define a Maven integration profile and Failsafe tests against the isolated test database. Add npm scripts for lint, typecheck, test and build matching [AGENTS.md](AGENTS.md). Build the UI with Next.js, Tailwind, shadcn/ui and a browser QR scanner such as html5-qrcode. Render QR locally. Load camera-dependent code only on the client.

Lock exact compatible packages in the build manifests, lockfile and image digests after a successful bootstrap. Document the versions in the run log. Do not let a moving image tag change between rehearsal and demo.

## Compose contract

Use project `splitgrid-lab` and file `infrastructure/compose.yaml`. Define services `yb1`, `yb2`, `yb3`, `api` and `web`. Add one-shot `migrate` and `seed` services. Use a private bridge with stable resolvable node addresses and one named volume per database service. Keep automatic restarts disabled during intentional node loss. Expose web at `127.0.0.1:3000`. If direct API access is needed for tests, bind it to `127.0.0.1:8080`. No DB port needs host publication.

| Setting | Implementation value |
|---|---|
| YB_IMAGE | One verified YugabyteDB image digest used on all three nodes |
| DB_NAME | splitgrid |
| DB_USER | sg_app |
| DB_PASSWORD | Local runtime secret, separate from owner and migration credentials |
| SPRING_DATASOURCE_DRIVER_CLASS_NAME | com.yugabyte.Driver |
| SPRING_DATASOURCE_URL | jdbc:yugabytedb://yb1:5433,yb2:5433,yb3:5433/splitgrid?load-balance=true |
| JWT_ISSUER / JWT_AUDIENCE | splitgrid-lab / splitgrid-api |
| JWT_SIGNING_KEY | Local server-only secret or mounted signing key |
| API_UPSTREAM | http://api:8080 |
| CHAOS_ENABLED | false by default, read only in the dedicated lab build |

1. Choose a private subnet that does not collide with WSL or VPN routes. Assign three stable service addresses. For each node use `bin/yugabyted start` in foreground mode with its own persistent `--base_dir`, advertised reachable address, and `--cloud_location` such as `local.lab.z1`, `local.lab.z2` and `local.lab.z3`. Check the selected image's `start --help` for `--background=false` and auth options. Configure YSQL authentication consistently before seeding. Keep bootstrap credentials outside the app.
2. Start yb1 and wait for readiness. Start yb2 and yb3 in sequence with `--join=<yb1-address>` on initial creation. Use the same base directories on restart. Set zone placement with `bin/yugabyted configure data_placement --fault_tolerance=zone` against the running base directory. These are simulated zones on one laptop.
3. Verify all three nodes belong to one universe. Inspect master membership, tablet servers, RF 3 and tablet replica placement with the native admin tools or local UI. Run `SELECT * FROM yb_servers();` and check that three discovered hosts are reachable from the API network. A three-host discovery result alone does not establish RF. Verify a row written through one host is readable from another.
4. Bootstrap the empty splitgrid database and least-privilege roles as owner. Run Flyway separately against a reachable YSQL endpoint using a PostgreSQL-compatible migration URL. Apply runtime grants from [security](SECURITY.md). Seed once using the [database fixture](DATABASE_SCHEMA.md). Disable app auto-migration when using this one-shot job.
5. Start with a small Hikari pool, for example six connections, and set bounded timeouts. Confirm a fresh connection works with one seed unavailable. Configure the Next.js same-origin proxy and keep server credentials out of the browser.

These commands are the target runbook after creating the services and supplying local secrets. The `--wait` steps assume real health checks, including an authenticated YSQL query. Check cluster placement and provision the database and roles before the migration step.

```bash
cd ~/src/splitgrid
lab=(docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml)
"${lab[@]}" config --quiet
"${lab[@]}" up -d --wait yb1
"${lab[@]}" up -d --wait yb2
"${lab[@]}" up -d --wait yb3
"${lab[@]}" ps
# Complete cluster placement, membership and owner bootstrap checks here.
"${lab[@]}" run --rm migrate
"${lab[@]}" run --rm seed
"${lab[@]}" up -d --build --wait api web
curl --fail --silent --show-error http://localhost:3000/ >/dev/null
```

A service health check during startup should test that individual node, without requiring all three to have joined. Keep readiness for financial tests separate from per-node startup. On failed startup inspect the specific container logs locally and redact secrets. Never use a volume wipe as a retry.

## Parallel delivery plan

| Time elapsed | A · backend | B · frontend | C · infrastructure and tests | Exit gate |
|---|---|---|---|---|
| 0–2 h | Scaffold, API DTOs, login | Profiles, page routes, typed fixtures | Verify WSL, cluster, versions | Agree on [routes](API_SPECIFICATION.md) and seed IDs |
| 2–5 h | V1, account locks, postings | Contract and wallet screens | Migrations, grants, Q1–Q6 | Balanced funding through API |
| 5–8 h | Accept, submit, guarded transitions | Real login and contract integration | Test state, concurrency and duplicates | T01 through funding, T02 |
| 8–11 h | Key claims, retries, atomic verify | QR presentation, scan, confirm, pending | Inject lost response, trace receipts | M1 complete, T03–T06 |
| 11–14 h | Holds, queue, resolution | Review screen, transaction list | Race and authorization tests | T07–T09 |
| 14–17 h | Metrics and one-shot lab barrier | Reliability view, receipt lookup | Operator script and restoration | T10 first rehearsal |
| 17–20 h | Repair retry and invariant defects | Error states, optional persistence | Quorum loss, fault injection, Q1–Q6 | T11–T13 and repeat T10 |
| 20–22 h | Freeze APIs, optional outbox | Accessibility and optional P1 | Rehearse, collect redacted evidence | Clean end-to-end fixture |
| 22–24 h | Support recovery and fixes | Present demo | Monitor cluster, operate faults | Timed demo and backup evidence |

## Decision points

- If cluster placement is unstable at hour 5, keep development moving on a disposable database while C fixes the cluster. Label any single-node tests accordingly. Preserve time for RF 3 verification.
- If the first payout is incomplete by hour 11, use the token paste flow and simple HTML forms. Defer charts, outbox, offline persistence and load testing. Keep ownership checks and server-side recovery.
- At hour 20 stop adding features. Rebuild from pinned versions, run the [test plan](TEST_PLAN.md), confirm that no credentials entered Git, and rehearse the [demo](DEMO_SCRIPT.md) twice. Report gaps honestly.

## Setup references

[Docker Desktop WSL2](https://docs.docker.com/desktop/features/wsl/) · [YugabyteDB Docker quick start](https://docs.yugabyte.com/stable/quick-start/docker/) · [yugabyted configuration](https://docs.yugabyte.com/stable/reference/configuration/yugabyted/) · [Smart driver](https://docs.yugabyte.com/stable/develop/drivers-orms/java/yugabyte-jdbc/)

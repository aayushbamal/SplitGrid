# SplitGrid — Setup & Startup Runbook (SETUP.md)

## 1. Host Prerequisites (Windows 11 + WSL2 + Docker Desktop)

This repository requires the following local tools. Install only from official distributions:

1. **WSL2 with Ubuntu** (run from elevated PowerShell, then reboot if prompted):
   ```powershell
   wsl --install -d Ubuntu
   wsl --status
   wsl --list --verbose
   ```
2. **Docker Desktop** with WSL2 backend enabled and integration turned on for your Ubuntu distro.
   - Note: Running three YugabyteDB nodes alongside the API and UI needs headroom; on a 16 GB laptop close heavy background apps and start without the optional `monitoring` profile.
3. **JDK 21 & Maven 3.9+** (inside Ubuntu WSL2 or on Windows for direct non-Docker builds):
   ```powershell
   # Windows option via winget (official Eclipse Adoptium Temurin 21):
   winget install --id EclipseAdoptium.Temurin.21.JDK -e
   winget install --id Apache.Maven -e
   ```
   Or inside Ubuntu WSL2: `sudo apt update && sudo apt install -y openjdk-21-jdk maven`.
4. **Node.js 20.9+ (22 LTS recommended)** and npm (Windows host already has `node v26.15.1` + `npm.cmd 11.21.3`; note PowerShell execution policy blocks `npm.ps1`, so use `npm.cmd` in PowerShell or `npm` inside WSL2/Git Bash).

## 2. Configure Local Secrets (`infrastructure/.env`)

Copy the template and replace **every** `CHANGE_ME_*` value with strong random local secrets (never commit `infrastructure/.env`):

```bash
cp infrastructure/.env.example infrastructure/.env
chmod 600 infrastructure/.env
```

Generate a random HS256 JWT signing key (>= 32 bytes base64):
```bash
openssl rand -base64 48
```

Generate distinct local passwords for:
- `DB_SUPER_PASSWORD`, `DB_OWNER_PASSWORD`, `DB_SETUP_PASSWORD`, `DB_PASSWORD`
- `SEED_CLIENT_PASSWORD`, `SEED_WORKER_PASSWORD`, `SEED_ADMIN_PASSWORD`, `SEED_OTHER_PASSWORD`
- `GRAFANA_ADMIN_PASSWORD` (optional monitoring profile only)

## 3. Start Three-Node YugabyteDB Cluster (`RF=3`)

Run from the repository root inside Ubuntu WSL2:

```bash
lab=(docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml)

# Validate Compose configuration
"${lab[@]}" config --quiet

# Start each YugabyteDB node in sequence and wait for individual YSQL health checks
"${lab[@]}" up -d --wait yb1
"${lab[@]}" up -d --wait yb2
"${lab[@]}" up -d --wait yb3
"${lab[@]}" ps
```

Optional — pin exact immutable image digest after first pull:
```bash
docker inspect --format='{{index .RepoDigests 0}}' yugabytedb/yugabyte:2024.2.12.0-b74
# Update YB_IMAGE in infrastructure/.env with the returned sha256 digest.
```

## 4. Configure Placement, Roles, Migrations, Grants & Seed

```bash
# 1. Configure zone fault tolerance (RF=3), verify yb_servers(), create splitgrid DB & roles (sg_owner, sg_setup, sg_app)
bash infrastructure/scripts/bootstrap-cluster.sh

# 2. Verify cluster membership & container labels
EXPECTED_CONTEXT="$(docker context show)" bash chaos/verify-cluster.sh

# 3. Run one-shot Flyway migration (V1__core.sql + V2__notifications.sql) as sg_owner
"${lab[@]}" run --rm --build migrate

# 4. Apply least-privilege runtime grants & wallet-insert trigger as sg_owner
bash infrastructure/scripts/apply-grants.sh

# 5. Seed fixed demo users & opening wallets as sg_setup (idempotent check; aborts on unexpected rows)
"${lab[@]}" run --rm seed
```

### Seeded Demo Identities

| Email | Role | Fixed UUID | Opening Balance (paise / INR) |
|---|---|---|---:|
| `client@example.test` | `CLIENT` | `00000000-0000-4000-8000-000000000001` | `2000000` (₹20,000.00) |
| `worker@example.test` | `WORKER` | `00000000-0000-4000-8000-000000000002` | `0` (₹0.00) |
| `admin@example.test` | `ADMIN` | `00000000-0000-4000-8000-000000000003` | No wallet |
| `other@example.test` | `CLIENT` | `00000000-0000-4000-8000-000000000004` | `0` (₹0.00) |

Passwords are ONLY the local values you set in `infrastructure/.env` (`SEED_*_PASSWORD`).

## 5. Build and Start API + Web UI

```bash
"${lab[@]}" up -d --build --wait api web
curl --fail --silent --show-error http://127.0.0.1:3000/ >/dev/null
```

- **Web UI:** `http://localhost:3000` (open Client, Worker, and Admin in **separate browser profiles**).
- **API (loopback, optional direct testing):** `http://127.0.0.1:8080`
- **OpenAPI / Swagger UI:** `http://127.0.0.1:8080/swagger-ui.html` (when `SWAGGER_ENABLED=true`)
- **Optional Prometheus & Grafana (P1):**
  ```bash
  "${lab[@]}" --profile monitoring up -d prometheus grafana
  # Prometheus: http://127.0.0.1:9090  |  Grafana: http://127.0.0.1:3001
  ```

## 6. Running Automated Tests

```bash
# Backend unit tests
(cd backend && ./mvnw test)

# Backend integration tests (requires Docker for Testcontainers YugabyteDB)
(cd backend && ./mvnw verify -Pintegration)

# Frontend checks (on Windows PowerShell replace npm with npm.cmd)
(cd frontend && npm run lint && npm run typecheck && npm test && npm run build)

# Frontend Playwright E2E (against running stack)
(cd frontend && E2E_CLIENT_PASSWORD=... E2E_WORKER_PASSWORD=... E2E_ADMIN_PASSWORD=... npm run test:e2e)
```

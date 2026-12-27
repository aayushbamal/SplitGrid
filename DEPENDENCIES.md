# SplitGrid — Dependencies & Pinned Versions (DEPENDENCIES.md)

Last updated: 2026-12-28

## Local Runtime Prerequisites
| Tool | Recommended Version | Requirement | Notes |
|---|---|---|---|
| Docker Engine + Compose v2 | Latest stable (WSL2 backend on Windows) | Required | Builds & runs the 3-node YugabyteDB cluster, `migrate`, `seed`, `api`, and `web`. |
| WSL2 (Ubuntu) | Ubuntu LTS | Required on Windows | Hosts the Docker Desktop WSL2 engine and runs Bash scripts in `chaos/` and `infrastructure/scripts/`. |
| Node.js | 20.9+ (22 LTS recommended; tested through 26.x) | Optional (for local frontend checks/dev) | Used for `lint`, `typecheck`, `test`, and `build` outside Docker. |
| npm | 10+ / 11+ | Optional (use `npm.cmd` in PowerShell) | Lockfile pinned at `frontend/package-lock.json`. |
| Java (JDK) | 21 (Eclipse Temurin) | Optional (Docker already builds with Temurin 21) | Needed only for direct host-side Maven builds or Testcontainers. |
| Apache Maven | 3.9.x (`./mvnw` wrapper included) | Optional | Used inside `backend/Dockerfile` or for direct host builds. |
| Git | 2.40+ | Required | Also bundles Git Bash on Windows for script syntax checks. |

## Backend Dependencies (`backend/pom.xml`)
| Group:Artifact | Version | Purpose |
|---|---|---|
| `org.springframework.boot:spring-boot-starter-parent` | `3.5.16` | Parent BOM (Java 21, Spring 6.2, Spring Security 6.5, Flyway 11.x, Testcontainers 1.21.x, Micrometer, JUnit 5). |
| `org.springframework.boot:spring-boot-starter-web` | BOM | Spring MVC REST API & Jackson JSON. |
| `org.springframework.boot:spring-boot-starter-validation` | BOM | Jakarta Bean Validation on request DTOs. |
| `org.springframework.boot:spring-boot-starter-security` | BOM | Security filter chain & `Argon2PasswordEncoder`. |
| `org.springframework.boot:spring-boot-starter-oauth2-resource-server` | BOM | Nimbus JWT encoder/decoder & resource server auth. |
| `org.springframework.boot:spring-boot-starter-jdbc` | BOM | `JdbcTemplate`, `TransactionTemplate`, HikariCP. |
| `org.springframework.boot:spring-boot-starter-actuator` | BOM | Health checks & metrics endpoint. |
| `io.micrometer:micrometer-registry-prometheus` | BOM | Optional Prometheus scrape endpoint (`/actuator/prometheus`). |
| `org.flywaydb:flyway-core` | BOM | Schema migration execution & boot validation. |
| `org.flywaydb:flyway-database-postgresql` | BOM | PostgreSQL/YSQL Flyway database support. |
| `com.yugabyte:jdbc-yugabytedb` | `42.7.3-yb-7` | Topology-aware YugabyteDB Smart JDBC Driver (`com.yugabyte.Driver`). |
| `org.postgresql:postgresql` | BOM | Standard PostgreSQL driver for Flyway migration/validation compatibility. |
| `org.bouncycastle:bcprov-jdk18on` | `1.87` | Backing implementation for Spring Security `Argon2PasswordEncoder` (Argon2id). |
| `com.google.zxing:core` / `javase` | `3.6.0` | Server-side QR encode/decode helper and tests. |
| `org.springdoc:springdoc-openapi-starter-webmvc-ui` | `2.8.17` | OpenAPI 3 specification & Swagger UI generation. |
| `org.testcontainers:yugabytedb` / `junit-jupiter` | BOM | Integration tests against disposable YugabyteDB container. |

## Frontend Dependencies (`frontend/package.json`)
| Package | Version | Purpose |
|---|---|---|
| `next` | `16.5.3` | App Router, TypeScript, same-origin API proxy route handler. |
| `react` / `react-dom` | `19.3.1` | UI runtime. |
| `tailwindcss` / `@tailwindcss/postcss` | `4.3.5` | CSS-first utility styling. |
| `html5-qrcode` | `2.3.9` | Client-only camera QR scanner (loaded on explicit user click). |
| `qrcode` | `1.5.4` | Local client-side QR rendering (never sends tokens off-device). |
| `lucide-react` | `1.96.0` | UI icons. |
| `zod` | `4.6.7` | Runtime schema validation matching `API_SPECIFICATION.md`. |
| `recharts` | Pinned in `package-lock.json` | Reliability & reconciliation visualization charts. |
| `vitest` | Pinned in `package-lock.json` | Unit tests for money, validation, recovery, IndexedDB. |
| `@playwright/test` | Pinned in `package-lock.json` | Isolated multi-profile browser E2E tests. |

## Infrastructure Images (`infrastructure/compose.yaml`)
| Service | Image Tag | Notes |
|---|---|---|
| `yb1`, `yb2`, `yb3` | `yugabytedb/yugabyte:2024.2.12.0-b74` | Verified digest: `sha256:4cfc37acbe9cbf220b15f0996b8f24c247953390a9c24c836ff9718d029e5476`. |
| `api` | Built locally (`backend/Dockerfile`: `maven:3.9.9-eclipse-temurin-21` / `eclipse-temurin:21-jre-jammy`) | Private bridge network + loopback port mapping. |
| `web` | Built locally (`frontend/Dockerfile`: `node:22-alpine`) | Published on loopback (`WEB_HOST_PORT`, default `3000`). |
| `prometheus` (profile `monitoring`) | `prom/prometheus:v3.2.1` | Optional P1 monitoring. |
| `grafana` (profile `monitoring`) | `grafana/grafana:11.5.2` | Optional P1 dashboards. |

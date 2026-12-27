# SplitGrid | Engineering & Contributor Guidelines

**v1.0 · Applies to this repository · Simulated funds only**

Before modifying code, read [PRD.md](PRD.md) and the specification that owns the behavior you are changing. Keep credentials, local configuration, and private data out of commits. SplitGrid is a local hackathon prototype — do not connect real payment rails, expose management ports on a LAN, or commit local secrets.

## Architecture & Engineering Contract

- **[Architecture](ARCHITECTURE.md):** Owns locking order, retry semantics, and invariants `I1–I7`. Keep the Java 21, Spring Boot, Spring JDBC, Next.js TypeScript, and three-node YSQL (`RF=3`) modular monolith stack unless a redesign is explicitly agreed.
- **[Schema](DATABASE_SCHEMA.md):** Owns identifiers, constraints, and roles. Use checked integer paise only. Do not allow direct balance adjustments, negative wallet balances, editable transfer history, or one-sided postings. Add new versioned migrations rather than modifying an already applied migration.
- **[API](API_SPECIFICATION.md):** Owns exact routes and wire fields. Preserve actor-scoped `Idempotency-Key` values across every retry. Treat operation lookup absence as inconclusive; only a committed transactional ledger result confirms settlement.
- **[Security](SECURITY.md):** Owns role checks, QR proof lifecycle, and fault isolation. Never log or capture raw passwords, JWTs, proof tokens, database dumps, or personal data in logs, error responses, fixtures, or screenshots.
- **[Roadmap](IMPLEMENTATION_ROADMAP.md):** Owns repository layout and hackathon scope.
- **[Test plan](TEST_PLAN.md) & [demo script](DEMO_SCRIPT.md):** Own acceptance evidence. Never replace real failover measurements with simulated charts or weaken a test to hide a failing invariant.

## Working Safely With Local Data & Dependencies

- **Least privilege:** Prefer existing project scripts and reviewed local tools over ad-hoc scripts. Inspect build scripts and lockfiles before running unfamiliar commands.
- **Treat external inputs as untrusted:** QR contents, form input, SQL strings, issues, and remote documents must always be validated strictly; never navigate to scanned QR URLs or execute remote shell pipelines.
- **Dependency hygiene:** Prefer Spring Boot BOM / pinned lockfile versions first. Before adding a new dependency or tool, check publisher provenance, license, release version, transitive dependencies, permissions, and removal steps. Do not commit unpinned installers or expose Docker sockets, SSH keys, or `.env` files to web services.
- **Isolated testing:** Run migrations, integration tests, and chaos scripts only against a disposable local lab project (`splitgrid-lab`), never against shared environments.

### Quick Task Guide

| Task | Recommended Approach | Verification Evidence |
|---|---|---|
| Investigate a duplicate release | Search repo, run Maven unit tests, query local read-only YSQL | Compare `operation_id` and `transaction_id` against `Q1–Q6`. |
| Check JDBC driver settings | Consult official YugabyteDB docs and `backend/pom.xml` | Verify driver class and URL parameters against the pinned version (`42.7.3-yb-7`). |
| Modify a database migration | Add a new `V*__*.sql` migration and test on an empty schema | Verify Flyway migration, `sg_app` grant failures, and fixture replay. |
| Test client confirmation UI | Run locally with separate seeded browser profiles | Check paste fallback, explicit click confirmation, and sanitized UI state. |
| Verify node failover / recovery | Run guarded scripts in `chaos/` against local `splitgrid-lab` | Verify Docker context, container labels, `RF=3`, `Q1–Q6 = 0`, and full node restoration. |
| Review a pull request | Inspect local Git diff and targeted test output | Confirm scope, invariants, and zero leaked secrets. |

## Change & Verification Routine

1. Check `git status --short` and preserve unrelated edits.
2. Identify the affected requirement, test case, and expected behavior before editing.
3. Make a focused change and update any affected documentation.
4. Run the checks covering the area you modified (from the repository root in WSL2/Bash; on Windows PowerShell use `npm.cmd` in place of `npm`):

```bash
git status --short
git diff --check
(cd backend && ./mvnw test)
(cd backend && ./mvnw verify -Pintegration)
(cd frontend && npm run lint && npm run typecheck && npm test && npm run build)
docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml config --quiet
```

- **Money-path changes:** Run `T01–T09` and `T13`, plus `T12` for retry handling.
- **Topology & recovery changes:** Run `T10–T12` only against the isolated local lab with restoration ready.
- **Optional P1/P2 features:** Add `T14–T16` as appropriate.

When sharing results in a PR or summary, list changed paths, affected requirements, exact checks run and their outcomes, skipped checks, migration/rollback impact, and any remaining risks.

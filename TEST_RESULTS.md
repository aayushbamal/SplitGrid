# SplitGrid — Test Results & Evidence (TEST_RESULTS.md)

Last updated: 2026-12-28 (Live 3-Node YugabyteDB RF=3 Run Recorded)

## Executed Checks (Real Observed Outcomes)
| Check | Command / Tool | Result | Evidence |
|---|---|---|---|
| Docker Compose Config | `docker compose config --quiet` | PASS | Exit `0` (Docker `29.10.2` / Compose `v5.8.1`, `desktop-linux`, 12 CPUs, 7.57 GiB VM RAM). |
| 3-Node YugabyteDB RF=3 | `up -d --wait yb1/yb2/yb3` + `bootstrap-cluster.sh` + `verify-cluster.sh` | PASS | All 3 nodes healthy (`local.lab.z1/z2/z3`, ~500 MiB total RAM), `Replication Factor: 3`, `yb_servers() = 3`, Universe UUID `84b2cd8c-6657-45ac-b34d-1f5a452db985`, image digest `sha256:4cfc37acbe9cbf220b15f0996b8f24c247953390a9c24c836ff9718d029e5476`. |
| Backend Compile & Unit Tests | `docker compose build api` (`mvn -B package`) | PASS | 59 main + 9 test Java files compiled; **31/31 JUnit 5 tests passed**, 0 failures, 0 errors (including `CommandRunnerTest` T12, `MoneyUtilsTest`, `RequestFingerprintTest`, `SqlErrorClassifierTest`, `ProofTokenServiceTest`, `DisputeTriageTest`, `RateLimiterServiceTest`, `StrictJsonDeserializationTest`). |
| Flyway Migrations & Grants | `run --rm migrate` + `apply-grants.sh` + `run --rm seed` | PASS | `executed=2, targetSchemaVersion=2, success=true` (`V1__core.sql`, `V2__notifications.sql`); least-privilege grants + `trg_enforce_runtime_account_insert` applied; 4 Argon2id users + 3 wallets (`2000000` paise total) seeded. |
| Frontend Container Build | `docker compose build web` (`next build`) | PASS | Next.js 16.5.3 standalone built cleanly; `npm ci`: 0 vulnerabilities. |
| Frontend Local Checks | `typecheck`, `lint`, `test`, `build` | PASS | `tsc` 0 errors, `eslint` 0 errors/warnings, Vitest 9/9 passed, `next build` exit `0`. |
| Live `Market delivery` E2E (T01–T03, T05, T08, T09, T15) | HTTP via Next.js proxy `http://127.0.0.1:3002/api/v1` | PASS | Login (all 4 accounts, HS256 JWT w/ `kid`), admin wallet `403`, create `201`, other-client `404`, accept `200`, fund `200` + replay `Idempotency-Replayed: true` + dup `409`, M1 QR rotate (old `422`), verify `200` + replay `true` + key reuse `409` + terminal new key `409`, lookup own `200` / other `404`, M2 verify `200`, M3 dispute `201` (`queue=DELIVERY`, frozen `300000`), admin resolve `REFUND` (`CLOSED`) + double-resolve `409`, final balances `1300000/0/700000`, 4 tx, 8 entries, `delivered_events=4`, `metrics`: `yb1:True,yb2:True,yb3:True`, `reconciliation`: `Q1=0..Q6=0`. |
| Runtime DB Grant Negative Tests (`sg_app`) | `ysqlsh -U sg_app` | PASS | `UPDATE ledger_entries` denied, `DELETE FROM ledger_transactions` denied, `INSERT` `WALLET` blocked by `enforce_runtime_account_insert()` trigger, wrong password denied (`FATAL`). |
| Cross-Node RF=3 Read Consistency | `ysqlsh` direct to `yb1`, `yb2`, `yb3` | PASS | All 3 nodes returned identical `2000000|8|4` (`sum|entries|delivered_events`). |
| OpenAPI Route Verification | `GET http://127.0.0.1:8082/v3/api-docs` | PASS | 16 paths matching `API_SPECIFICATION.md` verbatim. |
| Live `yb3` `SIGKILL` Failover & Recovery (Trial 1) | `compose kill -s SIGKILL yb3` | FAIL (Bug Found & Fixed) | Returned `401` (auth DB lookup threw on dead `yb3` socket) and `503` after `10148ms` (`socketTimeout=5`). Led to fixes in `SecurityConfig.java` (3x retry + `503 RETRY_LATER`) and `application.yml` (`socketTimeout=2`, `tcpKeepAlive=true`). Zero ledger corruption (`2000000`, `Q1–Q6 = 0`). |
| Live `yb3` `SIGKILL` Failover & Recovery (Trial 2) | `compose kill -s SIGKILL yb3` | PARTIAL (Safe / Slow) | Zero `401`/`500`: returned honest `503 UNKNOWN_OUTCOME` (`8342ms`, `retries=5`, `unknownOutcomes=1`) while Smart JDBC flipped `172.29.0.13` UP/DOWN during YugabyteDB's default 60s master heartbeat timeout. `yb1:True,yb2:True,yb3:False`, `Q1–Q6 = 0` during outage and after restore; restored `yb3` conserved `2000000` paise and returned `yb1:True,yb2:True,yb3:True`. |
| Live Security Headers & Proxy Checks | `curl.exe` | PASS | CSP, `X-Frame-Options: DENY`, `nosniff`, `no-referrer`, `Permissions-Policy`, `cache-control: no-store`, offline `503 RETRY_LATER`/`UNKNOWN_OUTCOME`, path traversal `400 INVALID_INPUT`. |

## Still Unexecuted (`TEST_PLAN.md` Traceability)
| ID(s) | Status | Reason |
|---|---|---|
| T04 (100-way concurrent verify) | PARTIAL | `10×` concurrent same-key replay passed (`live-4`); full 100-request concurrency barrier not yet run. |
| T06 (pre-commit kill / post-commit drop hook) | PARTIAL | Post-commit response drop verified live (`live-4`, `CHAOS_ENABLED` restored to `false`); pre-commit kill variant not yet run. |
| T07 / T13 full fault-injection (`mvn verify -Pintegration`) | NOT_RUN | Testcontainers import fixed (`org.testcontainers.containers`); requires local JDK 21 + Maven + Docker socket access. |
| T10 (timed M2 pre-commit barrier script `chaos/interrupt-m2.sh`) | PARTIAL | Direct `yb3` `SIGKILL` tested twice (`live-2`, `live-3`); barrier-synchronized `interrupt-m2.sh` trial not yet executed. |
| T11 (2-of-3 quorum loss) | NOT_RUN | `chaos/t11-quorum-loss.sh` syntax-checked; live quorum-loss trial not yet executed. |
| T14 (live browser reload + IndexedDB) / T16 (k6 load) | NOT_RUN | Unit-tested helpers; live reload E2E and k6 not yet run. |

## Trial Log (`TEST_PLAN.md` CSV Header)
```text
run_id,test_id,revision,node,operation_id,transaction_id,stage,elapsed_ms,attempt_count,http_outcome,ack_missing,duplicate_settlements,Q1,Q2,Q3,Q4,Q5,Q6,restored,verdict,notes
live-1,T01-T03-T05-T08-T09-T15,working-tree,yb1-yb3,multiple,multiple,full-stack,unknown,1,200/201/403/404/409/422,0,0,0,0,0,0,0,0,yes,PASS,All assertions passed via Next.js proxy on 127.0.0.1:3002; all 3 nodes returned 2000000|8|4
live-2,T10-direct-1,working-tree,yb3,ce9087e3-2cfd-44d3-8a38-f64ec65057bf,none,post-kill,10148,2,401/503,0,0,0,0,0,0,0,0,yes,FAIL,Found auth DB lookup 401 bug & 5s socketTimeout; fixed in SecurityConfig + application.yml
live-3,T10-direct-2,working-tree,yb3,9840b4f1-5075-467d-afef-11fb972e420b,none,post-kill,8342,4,503,0,0,0,0,0,0,0,0,yes,INCONCLUSIVE,No 401/500 and Q1-Q6=0; Smart JDBC kept retrying yb3 during default 60s master heartbeat window
live-4,T06-T04-10x-dispute-release,working-tree,yb1-yb3,6024b1ca-8fca-4056-a114-1ade98943545,f1f06360-e0f4-4b5d-aeb4-d911d16706ba,post-commit-drop,unknown,12,503->200/409,0,0,0,0,0,0,0,0,n/a,PASS,ChaosHook dropped response post-commit (503 UNKNOWN_OUTCOME, worker +200000 already committed); GET /operations returned 200 COMMITTED; same-key + 10x concurrent retries returned 100% replayed=true unique tx=1; new-key returned 409 STATE_CONFLICT; worker dispute OTHER->GENERAL resolved RELEASE (CLOSED); PENDING dispute returned 409; global sum_open=sum_bal=2000000; CHAOS_ENABLED restored to false
```

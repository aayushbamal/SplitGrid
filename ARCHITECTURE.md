# SplitGrid | Architecture and transaction design

**v1.0 · Design authority for transaction boundaries and failure handling**

Read [product states](PRD.md), [schema](DATABASE_SCHEMA.md) and [wire contract](API_SPECIFICATION.md) together. Each financial outcome is an internal transfer of simulated INR.

## Deployment

```text
Windows browser profiles (client, worker, admin)
    │ http://localhost:3000, same-origin /api/v1 proxy
    ▼
Next.js + TypeScript ──────► Spring Boot API :8080 (Java 21)
                                 │  Spring JDBC / HikariCP
                                 │  YugabyteDB smart JDBC, three seed hosts
                                 ▼
                         yb1      yb2      yb3
                       YSQL :5433 on a private Compose network
                       One volume per node, one universe, RF 3

WSL2 terminal ──► scoped Docker Compose commands
Optional Prometheus + Grafana ◄── internal application metrics
```

Run the API inside the same network so addresses discovered by the driver are reachable. The UI may run inside Compose with a server-side rewrite to `http://api:8080`. Publish only loopback ports. Keep that upstream URL out of browser code. The API, UI and laptop remain single points of failure. During API restart the client can recover committed operations by key.

## Components and data ownership

| Module | Responsibility | Writes |
|---|---|---|
| auth | Login, token validation, actor identity and resource checks | Seeded users through a separate setup role |
| contract | Terms, participation, submission and closing conditions | contracts, milestones |
| proof | QR issuance, expiry, rotation and consumption | delivery_proofs |
| dispute | Hold, deterministic queue routing and admin decision | disputes |
| ledger | Exclusive posting path for fund, release and refund | accounts, ledger_transactions, ledger_entries |
| command | Key claim, transaction scope, retries and receipt | idempotency_keys, audit_logs |
| reliability | Health probes, reconciliation, optional event delivery | reconciliation_runs, optional outbox_events and delivered_events |

Use a modular monolith. One application command can call several modules on the same JDBC connection. Keep controllers thin. Build DTOs in the service, validate them at the boundary and never expose database entities directly. No independent commit in a nested service.

## Financial invariants

| ID | Rule enforced on every committed snapshot |
|---|---|
| I1 | Each transfer has exactly two distinct accounts and two nonzero signed entries. Their sum is zero and their absolute values equal the transfer amount. |
| I2 | Each balance equals its immutable opening amount plus signed postings. All accounts remain nonnegative. The sum equals the sum of openings. |
| I3 | Each contract has one escrow. CREATED and ACCEPTED have zero funding. ACTIVE and CLOSED have one FUND equal to the sum of milestones. |
| I4 | Each milestone has at most one settlement across RELEASE and REFUND. Its amount equals the agreed value. The client receives refunds and the worker receives releases. |
| I5 | An ACTIVE escrow equals PENDING + SUBMITTED + DISPUTED amounts. A CLOSED contract has no unsettled milestones and zero escrow. |
| I6 | A normal release has consumed proof. A disputed settlement has a matching admin resolution. OPEN cases and terminal statuses cannot coexist on a milestone. |
| I7 | One actor and operation key identify one committed request fingerprint and receipt. Each financial receipt references its unique ledger transaction. |

Use checked Java long arithmetic in paise. Initialize balances only in fixture creation. A balanced transfer to the wrong wallet still violates I4, so verify the destination independently.

## Command execution

Use an outer non-transactional command runner and a Spring `TransactionTemplate` set to `ISOLATION_SERIALIZABLE`. Execute one fresh transaction per attempt. Put the catch and backoff **outside** the template so commit exceptions are visible. Do not wrap the controller or retry loop in a larger transaction. Resolve every SQL error using the underlying SQLException, including chained exceptions.

1. Validate token, DTO, trusted actor, operation key and resource access. Resolve the parent contract from IDs in the path. Never take the actor or payout amount from the body.
2. Fingerprint the validated method, concrete path and normalized typed fields in fixed order using SHA-256. Reject unknown fields. Normalize timestamps to UTC, UUIDs to canonical text and numeric fields to decimal integers. Preserve array order. For QR input include the token digest in place of raw text. Never include bearer credentials.
3. Inside the transaction insert the actor/key claim with `ON CONFLICT (actor_id, operation_id) DO NOTHING RETURNING operation_id`. A loser reads the committed record and compares the fingerprint **before** checking current state or token expiry. Identical requests get the saved HTTP status and body. A different request returns KEY_REUSED. If the winner is invisible to this snapshot, abort and re-read on a new connection before retrying.
4. Recheck authorization under lock. Use the order contract → affected milestones in UUID order → proof → dispute → accounts in UUID order. For multiple accounts lock separately in sorted order. All mutations touching the same contract take the parent lock first. This intentionally serializes that contract. Creation inserts new rows and needs no pre-existing contract lock.
5. Apply the state guard, consume or revoke proof where required, then post through the ledger. Roll back on any unexpected row count. Lock both accounts before updates. Debit with `WHERE balance_minor >= :amount` and require exactly one returned row. Credit the exact same amount. Derive posting directions from stored identities.
6. Insert a transfer header and its two entries, or skip posting entirely for nonfinancial commands. Close a contract if the last open milestone settled. Append one audit row and optionally one outbox message. Store the final sanitized receipt in the key row. Commit once, then respond. Any validation failure rolls back the provisional claim. Never intentionally commit a provisional claim.
7. Verify and resolve both use this same path. QR issue is a separate rotation operation with no stored plaintext receipt. A lost issuance response is handled by requesting a fresh code.

### Transaction sequence for M2

```text
Client            API                  YSQL
  | verify(K, QR)  |                     |
  |--------------->| claim K, lock rows  |
  |                |-------------------->|
  |                | consume QR, post -400000 / +400000
  |                | save receipt, commit|
  |                |-------------------->|
  |      X lost response                 |
  | GET operations/K                     |
  |--------------->| fresh strong read   |
  |<---------------| committed receipt   |
```

A second browser sending a different key meets the state guard or the unique settlement constraint. It cannot create another payout independently of request-key retention. For the lab keep committed keys for the full fixture lifetime.

## Failure policy

| Signal | Action |
|---|---|
| SQLSTATE 40001 or 40P01 with known abort | Roll back. Retry the entire command with the original key and a fresh snapshot. |
| Connection loss, timeout during commit, or uncertain transport failure | Discard the failed connection. Read the key from a healthy connection with strong consistency. If committed, compare and replay. If absent, the original may still commit. Only the identical keyed command may re-enter the claim path. |
| Unique violation 23505 | Roll back and classify by named constraint. For a key race, resolve the existing result. For duplicate settlement/funding under another key return STATE_CONFLICT. Treat unexpected constraints as internal errors. |
| Invalid proof, insufficient funds, unauthorized actor or stale state | Roll back and return the documented error. No automatic retries. |
| No healthy connection or no majority | End within the request budget. Use 503 UNKNOWN_OUTCOME when submission may have committed and 503 RETRY_LATER for known abort/unavailable before submission. |

Default to four total attempts per HTTP command with full jitter up to 50, 100 and 200 ms before attempts 2–4. Use an 8-second overall budget including pool acquisition, SQL, commit and backoff. Set bounded connection, socket and statement timeouts against the remaining budget. An elapsed deadline during commit means unknown outcome. Keep the browser timeout above the server budget. A retry never changes the operation key. No follower reads for operation recovery.

Keep pending operation references in memory for P0. P1 adds a reference in IndexedDB for reload recovery. Poll with capped backoff, stop after 30 seconds and expose a manual check. A missing lookup alone never proves failure. Once the original token is unavailable, refresh the milestone, recover the key and obtain explicit confirmation before using a new proof. The settlement constraint still applies. See [API recovery rules](API_SPECIFICATION.md).

## Availability and observation

Raft groups replicate tablets. With three voting replicas, a majority requires two. Different tablets can have different leaders. Losing one healthy replica can cause transient elections and broken client connections. Losing two makes affected writes unavailable. Verify actual replica placement and master membership before testing. Three green containers alone prove neither condition.

Use separate low-timeout direct probes for each host, bypassing load balancing, and mark their results as endpoint reachability. Compare them with cluster membership from native tooling. Expose retry, replay and unknown-outcome counters, a timestamped reconciliation report and latency histograms. Avoid high-cardinality labels. A restarted process resets in-memory counters. Durable ledger rows and stored receipts decide correctness.

### Optional outbox

Insert an event keyed by transfer ID inside the posting commit. A scheduled worker scans due rows, locks one, inserts a local notification into delivered_events with a unique event ID and marks the row delivered. Commit the local insert and update together. Duplicate delivery attempts are harmless. For a failed attempt, roll back and update attempts and next try separately if still pending. Back off exponentially to 60 seconds and flag after five failures. Never rerun the financial command to repair notifications. External providers would need their own idempotency and reconciliation protocol.

## Engineering references

- [YugabyteDB replication](https://docs.yugabyte.com/stable/architecture/docdb-replication/replication/) covers per-tablet Raft groups.
- [YSQL transaction retries](https://docs.yugabyte.com/stable/develop/learn/transactions/transactions-retries-ysql/) distinguishes known aborts from uncertain commits.
- [Smart JDBC driver](https://docs.yugabyte.com/stable/develop/drivers-orms/java/yugabyte-jdbc/) documents seed hosts, driver class and connection balancing.

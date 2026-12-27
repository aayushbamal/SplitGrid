# SplitGrid | Verification and chaos testing

**v1.0 · Expected results only · No run has been recorded**

Begin with the [roadmap environment](IMPLEMENTATION_ROADMAP.md), [worked fixture](PRD.md), [HTTP contract](API_SPECIFICATION.md) and [Q1–Q6](DATABASE_SCHEMA.md). Use a fresh isolated fixture per test unless a checkpoint is specified. Keep identifiers in the test context. Each run records commit, image digest, driver version, RF, membership, resource limits, concurrency, seed, elapsed times and sanitized results.

## Test layers

- JUnit 5 unit tests cover legal and forbidden transitions, arithmetic bounds, fingerprint stability, triage and retry classification. Inject a clock and sleeper where applicable. Include parameterized tests for each state and actor.
- Spring integration tests apply real migrations and exercise the smart driver against YugabyteDB. Use Testcontainers for disposable tests when available and the three-node lab for failover. Synchronize concurrent calls with a barrier on separate connections. Avoid a test transaction that rolls back the very commits being checked.
- Browser tests use isolated client and worker sessions. Exercise paste fallback, confirm, reload and offline indicators, plus admin review. Assert accessible status text and button state. Run direct HTTP tests to bypass button debouncing.
- Independent verification reads the committed tables on a fresh strong snapshot, runs every reconciliation query and compares all acknowledged operation IDs with durable receipts. No cached UI number counts as evidence.

## Traceable cases

| ID | Procedure | Expected assertions |
|---|---|---|
| T01 | Run create → accept → fund → submit → issue → verify for M1. Check each participant's view. | ACTIVE, M1 RELEASED, client 1000000, escrow 700000, worker 300000. Two transfers, four entries, zero findings. |
| T02 | Reject wrong total, zero, fractional paise, unaccepted funding and insufficient funds. Race two valid funding keys. | No invalid writes. Exactly one FUND, second key conflicts. Same-key replay returns the saved receipt. |
| T03 | Rotate QR, try old, expired and other milestone proof, then confirm a live proof. Retry with a new key. | Invalid proof while SUBMITTED returns 422. One valid consumption. Terminal request returns 409. Replay original key succeeds even after expiry. |
| T04 | Launch 100 identical verify requests, same actor and key. Repeat on a fresh fixture with 100 distinct keys. | One settlement per fixture. Successful same-key receipts match. Different-key losers see conflicts after recovery. Count 429 and 503 separately and resolve them before conclusions. |
| T05 | Reuse a committed key with a changed token, resource or amount. Reorder JSON properties in a valid replay. | Changed input returns 409 KEY_REUSED, equivalent typed input replays. No extra audit posting or balance change. |
| T06 | Interrupt the API before commit, then separately suppress a response after a confirmed commit. Recover with the original key. | First case rolls back all effects, including proof use. Second case returns the stored receipt. One settlement after recovery in each case. |
| T07 | Race verify against a dispute for the same SUBMITTED milestone, repeating 20 times on independent fixtures. | Exactly one wins. A held milestone has no settlement or consumed proof. A released milestone has no OPEN case. |
| T08 | Hold M3, check both queue mappings in separate runs, then resolve REFUND or RELEASE. Attempt opposite decision. | Hold changes no money. Final client/escrow/worker in paise is 1300000/0/700000 for refund or 1000000/0/1000000 for release. CLOSED. Second decision denied. |
| T09 | Use unrelated client, expired token, wrong role and wrong owner key lookup. Try updating ledger entries under runtime grants. Check logs and browser storage. | 401, 403 or scoped 404 as applicable. Ledger UPDATE denied. No sensitive credentials or proof values retained. |
| T10 | Interrupt the serving database node during M2 using the procedure below. Recover by original key and re-read after node returns. | One M2 RELEASE, client 1000000, escrow 300000, worker 700000. Record endpoint, interruption, retries and elapsed time. |
| T11 | In a separate isolated run remove two of three nodes before a fresh write. Restore the same volumes. | No newly acknowledged quorum-dependent write while majority is absent. UI stays pending or unavailable. Check original key and finish at most once after recovery. |
| T12 | Force 40001 and 40P01 independently at the transaction boundary. Inject uncertain commit and repeated known aborts. | Fresh transaction per retry, same key, no sleep while locks held. Four total attempts maximum per HTTP command. Exhaustion yields 503, ambiguous commits trigger lookup. |
| T13 | In a disposable test schema use the fixture owner to introduce one defect at a time. | Missing entry → Q1, changed balance → Q2, wrong reserve → Q3, missing consumed proof → Q4, swapped destination → Q5, missing committed receipt → Q6. Additional findings are allowed. Clean fixture returns zero. |
| T14 | P1 · Drop browser connection after sending, reload, reauthenticate and restore connectivity. | Pending reference contains no token. Lookup recovers original receipt. Another user cannot see the reference. |
| T15 | P1 · Stop the outbox worker and replay an event twice after restart. | One delivered_events row per event, no new ledger transaction. Financial commit survived worker loss. |
| T16 | P1 · Run bounded load and report status distribution and latency. | No failed invariants. Show observed throughput, tail latency and unresolved operations separately. |

Use explicit lab-only rate limit overrides for concurrency tests and report them. Keep a separate test with normal limits enabled. For T13, a missing receipt means an intentionally committed provisional claim with both response fields null. Never induce inconsistencies in the judging fixture.

## Reproducible node loss

1. Confirm three healthy master and tablet-server members, stable RF 3 placement, no outstanding under-replication, valid clocks and fresh Q1–Q6 counts of zero. Use separate healthy connections for observations. Fund and settle M1. Submit M2, issue its QR and retain key K in the client.
2. Enable a lab-only one-shot barrier for M2 after the first posting write and before commit. On the same JDBC connection obtain `SELECT inet_server_addr(), inet_server_port()` and map the address to a Compose service via the network inventory. Emit only the service, key, monotonic time and stage. Pause at most three seconds. Prepare the operator script to act on that signal automatically. If mapping is uncertain or the pause expires, skip injection and mark the run inconclusive.
3. The operator script kills that single validated container, records the instant and releases the barrier. The app follows normal recovery. A stopped SQL gateway may have hosted a tablet leader or only a follower. Describe exactly what was observed. Do not claim a specific leader election without replica evidence.
4. Check lookup and retry using the same key. Acquire a fresh snapshot, verify the M2 transfer, two matching entries and three cumulative transfers. Restore the same service and volume even if the assertion fails. Wait for full membership, placement and zero findings again.
5. For T11 use a separate run with two preselected nodes and recovery commands ready. Disable all further kills. Restore at least one immediately after the bounded failed write, then restore the remaining node and wait for stabilization. Never use volume deletion to recover.

The [demo](DEMO_SCRIPT.md) includes operator commands. For the two-node T11 test, prepare recovery for both services in advance. Use a separate test runner that holds both down only until the bounded write check completes. The one-node demo runner intentionally restores its target on exit. For T06 implement the response-loss hook after the transaction template returns and before HTTP delivery. A pre-commit crash test can use a local test process exit at the barrier followed by a restart. Never interpret a client timeout as proof that commit failed.

## Measures and evidence

- **Recovery interval** starts when the operator issues the kill and ends when the test client obtains the first confirmed successful M2 write or its committed receipt while the target remains down. Use a single monotonic observer. If confirmation requires restoration, report that explicitly. Target under 15 seconds. An operation committed before the kill is an invalid trial.
- **Duplicate settlements** sum the excess terminal transfers per milestone. **Lost acknowledged transfers** count acknowledged transaction IDs absent after stabilization. Require both zero, no negative balances, Q1–Q6 zero and no unresolved operations. Missing evidence is inconclusive.
- **Optional workload** uses k6 with up to 20 virtual users, 1,000 total requests and a fixed seed. Record hot-key replay traffic separately from distinct funded contracts. For distinct work, provision disjoint funded fixtures with known opening totals. Include p50/p95/p99 latency, timeouts, conflicts, 429s, 503s and durable transfers per second. Repeat three times. A single-node comparison uses an isolated fresh project with the same resource and workload assumptions.
- Store a redacted record per trial with the following headings. A missing timer or probe is unknown. Never invent a zero.

```text
run_id,test_id,revision,node,operation_id,transaction_id,stage,elapsed_ms,
attempt_count,http_outcome,ack_missing,duplicate_settlements,Q1,Q2,Q3,Q4,Q5,Q6,
restored,verdict,notes
```

Use PASS, FAIL, INCONCLUSIVE or SKIPPED. Block a successful resilience claim on any unresolved financial discrepancy. Report slow but correct recovery separately from integrity failure.

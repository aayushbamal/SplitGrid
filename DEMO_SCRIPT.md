# SplitGrid | Four-minute judging demo

**v1.0 · Presenter, client and worker browser profiles, local WSL operator**

The audience should be able to follow one ₹4,000 transfer from client approval through an interrupted database session to one recorded receipt. Use actual values from this run. The amounts below are checkpoints from the [PRD](PRD.md).

## Before the clock starts

- Use a fresh Market delivery fixture. Create and accept the contract before the timer starts. Leave it unfunded. Show the two separate sessions and admin report in labeled tabs. Log in shortly before judging so the 15-minute tokens remain valid.
- Confirm ₹20,000 client opening, ₹0 worker opening, zero escrow, one universe, RF 3, three healthy replicas and current Q1–Q6 counts of zero. Disable optional heavy load. Use the paste path if the camera is unreliable.
- Load the [roadmap](IMPLEMENTATION_ROADMAP.md) Compose array in the operator shell. Confirm the project and local engine. Prepare the one-shot M2 barrier and guarded operator script described below. Verify its target mapping in a rehearsal. Keep a separate recovery terminal open.
- Use large text. Hide raw proof values, credentials, logs containing secrets and unrelated tabs. Have a dated, redacted rehearsal capture available if live infrastructure fails. Label a recording before playing it.

## Live sequence

| Time | Presenter | Operator and visible evidence |
|---|---|---|
| 0:00–0:25 | “A supplier delivers three batches worth ₹10,000. If the restaurant loses the payment response, how can both sides know whether to retry?” | Show accepted terms, 30/40/30 crates, both wallets and the simulated-money label. |
| 0:25–0:50 | “The restaurant reserves the entire contract price before work begins.” | Client funds once. Show ₹10,000 client, ₹10,000 escrow and ₹0 worker. |
| 0:50–1:20 | “The supplier presents a one-time code. The customer checks the goods and confirms the exact amount.” | Worker submits M1 and issues QR. Client confirms. Show the ₹3,000 release and ₹7,000 remaining escrow. |
| 1:20–1:45 | “We’ll interrupt the database connection during the second payment.” | Submit M2, issue fresh proof, show ₹4,000 and arm the one-shot barrier for that milestone. Record the client operation ID K before sending. |
| 1:45–2:15 | “The request keeps the same identity while the system checks its outcome.” | Confirm once. The operator script stops the mapped node at the barrier. Show the actual connection or retry event. Check K while the node is down. If still pending, say so. |
| 2:15–2:50 | “This receipt tells us how much moved and which transaction recorded it.” | If confirmed, show exactly one M2 RELEASE, ₹10,000 client, ₹3,000 escrow and ₹7,000 worker. Repeat the identical in-memory request under K if available. Compare transaction IDs. Restore the node. |
| 2:50–3:25 | “The last shipment is short. Only its ₹3,000 is held.” | Worker submits M3. Client opens MISSING_ITEMS. Show DELIVERY queue and unchanged balances. Admin records a reason and chooses REFUND. |
| 3:25–4:00 | “The supplier earned ₹7,000. The client retained ₹13,000. Together they still hold the original ₹20,000.” | Show CLOSED, zero escrow, four transfers, eight entries, the latest complete reconciliation and actual recovery interval. State any unavailable result. |

If the app retries quickly, the audience may never see Pending. Use the trace timestamps. If the client no longer has the original proof, demonstrate lookup only and identify it as a lookup. Count a replay only if the server returned the replay header.

## Operator procedure

Build `chaos/interrupt-m2.sh` to wait for the one-shot local test signal from [T10](TEST_PLAN.md). Validate the operation ID, expected stage and fixture before invoking a kill. Map the serving SQL address to a service using local Docker network inventory. Do not parse a user-supplied command. The following Bash block is the guarded action for the runner, after it has validated the signal. Supply EXPECTED_CONTEXT from the locally reviewed Docker context, and TARGET from the verified mapping. Require RUN_DIR to exist and be private before starting the runner. The runner must timestamp the action with the same monotonic timer it uses for recovery.

```bash
set -euo pipefail
lab=(docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml)
test -z "${DOCKER_HOST:-}" || exit 2
test "$(docker context show)" = "${EXPECTED_CONTEXT:?}" || exit 2
case "${TARGET:?}" in yb1|yb2|yb3) ;; *) exit 2 ;; esac
cid=$("${lab[@]}" ps -q "$TARGET")
test -n "$cid" || exit 2
test "$(docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "$cid")" = splitgrid-lab
test "$(docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}}' "$cid")" = "$TARGET"
restore_node() { "${lab[@]}" start "$TARGET"; }
trap restore_node EXIT
trap 'exit 130' INT TERM
"${lab[@]}" kill -s SIGKILL "$TARGET"
"${lab[@]}" ps --all
# Keep the node down for the independent receipt observer, up to 30 seconds.
# The runner creates a fresh, private RUN_DIR for this trial.
for tick in {1..150}; do
  if test -f "${RUN_DIR:?}/observed"; then break; fi
  sleep 0.2
done
```

The independent observer writes `observed` after it has captured the receipt and the presenter has inspected the result. Exit restores the node. Before enabling the runner require a reviewed local socket, fresh run directory, no previous signal, three healthy members and no outstanding fault. If a terminal is lost, in the prepared recovery shell run `"${lab[@]}" start yb1 yb2 yb3`. Wait for membership and replica placement to recover. A container restart alone is insufficient evidence.

## When something goes wrong

| Observation | Safe response |
|---|---|
| Barrier missed or target unknown | Skip the kill. Say the timing could not be verified. Use the labeled rehearsal capture. |
| Unknown after 15 seconds | State that the timing target was missed. Keep K, check its status and restore service. Never submit a fresh payment to make the screen change. |
| No quorum or ledger discrepancy | Stop the financial sequence. Restore membership and display the actual diagnostic. Do not claim success. |
| QR expires | Check current state and any outstanding key. If still eligible, rotate proof and obtain explicit approval again. |
| Dashboard stale | Display the timestamp and a fresh independent query if available. Report unknown if checks cannot run. |

## Likely questions

**Why YugabyteDB?** The lab combines relational constraints and transactions with three replicated nodes. The application contributes key handling, authorization and matching ledger entries.

**What did the kill prove?** State the exact node and observed outcome. A gateway loss can break a connection even when a different replica leads the relevant tablet. A single laptop does not model an entire region losing power.

**Can this pay a bank account?** All amounts are simulation entries. An external transfer would require provider-specific settlement, reconciliation, security and compliance work.

**What counts as success?** One M2 transfer with the expected recipient, all acknowledged receipts still present, no unresolved operations and fresh zero-violation checks after recovery. Quote a timing result only when measured.

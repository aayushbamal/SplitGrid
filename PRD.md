# SplitGrid | Product requirements

**Version 1.0 · 24-hour build · Windows 11 with WSL2 · Simulated INR only**

Start here. The team has one day to show how a restaurant and a supplier can agree on three deliveries, reserve the price, and settle each delivery once even if the payment screen loses its connection. The strongest evidence is a ledger that still balances after an interrupted request and a real database node failure.

## Reading order and ownership

| Question | Authoritative document |
|---|---|
| What can each user do, and what ships first? | This document |
| Where do commits, locks and retries belong? | [Architecture](ARCHITECTURE.md) |
| Which rows and constraints enforce the rules? | [Database schema and reconciliation SQL](DATABASE_SCHEMA.md) |
| What does each screen send and receive? | [HTTP API](API_SPECIFICATION.md) |
| Who can approve, dispute or inject faults? | [Security](SECURITY.md) |
| How do we prove the results? | [Test plan](TEST_PLAN.md) |
| How do we set up WSL2 and divide the day? | [Implementation roadmap](IMPLEMENTATION_ROADMAP.md) |
| What do judges see? | [Demo script](DEMO_SCRIPT.md) |
| How should contributors choose tools and verify changes? | [Contributor guide](AGENTS.md) |

These files describe a proposed build. Commands refer to the repository the team will create. No application, infrastructure, credentials or benchmark results ship in this package. Keep the nine files together at repository root.

## Users and boundaries

- **Client** creates the agreement, funds it from a seeded wallet, reviews the exact work and approves a release or opens a dispute.
- **Worker** accepts the terms, verifies funding, submits a delivery and presents a short-lived QR. The worker can also dispute a submitted delivery.
- **Admin** reviews held funds and reads health and reconciliation reports. The admin cannot approve ordinary work or alter balances directly.
- **Demo operator** controls the isolated Docker project from WSL. This is a local operating role, with no web permission to stop containers.

Every view carries “Simulated INR · No real funds”. The MVP excludes bank connections, custodial services, cash-out, fees, identity verification, public registration, real geolocation and production availability claims. No claim of delivery quality follows from a QR alone. The named client expressly confirms the goods and amount.

## Scope and acceptance

| ID | Priority | Observable result | Tests |
|---|---|---|---|
| R1 | P0 | Two isolated browser sessions see their shared contract. A different user cannot access it. | T01, T09 |
| R2 | P0 | Worker accepts immutable terms before client reserves the entire amount. Duplicate funding produces one transfer. | T01, T02 |
| R3 | P0 | Worker submits a funded milestone. Client scans or pastes the QR token, sees terms, then selects Confirm and release. One database commit consumes the token and moves the exact amount. | T01, T03 |
| R4 | P0 | Lost responses show Pending confirmation. Same-key recovery returns the original receipt. Different keys cannot pay twice. | T04, T05, T06 |
| R5 | P0 | A dispute freezes only the named milestone. A rule assigns a queue and an admin can release or refund its full value with a reason. | T07, T08 |
| R6 | P0 | Operator terminates one database container while a request is open. Show the actual outcome, retry history, recovery interval and reconciliation counts. | T10, T11, T12 |
| R7 | P0 | An independent reconciliation compares postings, balances, proof, settlement and holds. Inconsistent records are flagged. | T13 |
| R8 | P1 | IndexedDB retains a non-secret operation reference across refresh. A background outbox can deliver a duplicate event safely. | T14, T15 |
| R9 | P1 | Grafana and a bounded load run supplement the live counters. | T16 |

P0 includes a basic read-only reliability view and manual same-key recovery. P1 can be dropped independently. Partial settlements, webhook verification, GPS, external payouts, AI summaries, automated deadline payouts and contract cancellation require a later design. The delivery date is informational.

## The worked example

Use one isolated fixture called **Market delivery**. A demo client starts with ₹20,000. The worker starts with zero. The three acceptance criteria are receipt of 30, 40 and 30 sealed crates respectively. Each milestone is independent once funded. Labels M1–M3 are display positions, while API identifiers are UUIDs.

| Checkpoint | Client | Escrow | Worker | Posted transfers since seed |
|---|---:|---:|---:|---:|
| Created and accepted | ₹20,000 | ₹0 | ₹0 | 0 |
| Fund ₹10,000 | ₹10,000 | ₹10,000 | ₹0 | 1 |
| M1 verified for ₹3,000 | ₹10,000 | ₹7,000 | ₹3,000 | 2 |
| M2 verified for ₹4,000 after recovery | ₹10,000 | ₹3,000 | ₹7,000 | 3 |
| M3 disputed for missing crates | ₹10,000 | ₹3,000 | ₹7,000 | 3 |
| Admin refunds M3 for ₹3,000 | ₹13,000 | ₹0 | ₹7,000 | 4 |

The last row has eight ledger entries. The total at every checkpoint is 2,000,000 paise. If the response for M2 disappears, the UI may still show the prior balances with a visible stale indicator. Only a confirmed receipt or fresh authoritative read can advance the display.

## State rules

| Entity | Valid transition | Actor and guard |
|---|---|---|
| Contract | CREATED → ACCEPTED | Assigned worker accepts all immutable terms |
| Contract | ACCEPTED → ACTIVE | Client funds once, creating the FUND transfer |
| Contract | ACTIVE → CLOSED | System closes in the last settlement transaction when every milestone is terminal |
| Milestone | PENDING → SUBMITTED | Assigned worker, ACTIVE contract |
| Milestone | SUBMITTED → RELEASED | Client confirms a live QR for that milestone |
| Milestone | SUBMITTED → DISPUTED | Either party opens one case before settlement. Revoke unused proof. |
| Milestone | DISPUTED → RELEASED or REFUNDED | Admin resolves an OPEN case with a recorded reason |
| Dispute | OPEN → RESOLVED | Same commit as the final transfer |

A QR issue or rotation keeps the milestone SUBMITTED. A dispute reason of MISSING_ITEMS or QUALITY routes to DELIVERY, and OTHER routes to GENERAL. Triage only selects the review queue. No transition leaves a terminal milestone. Closed includes mixed payouts and refunds. A post-settlement complaint lies outside this prototype.

## UI delivery checklist

1. **Sign in and switch views.** Seeded identities, separate profiles, keyboard navigation, role-specific menus. Sign-out clears local credentials and hides the previous account.
2. **Contract form.** Show worker, title, deadlines, criteria and integer-derived total. Reject excess decimals, blank criteria and mismatched totals before submission. Display the funded amount before enabling work.
3. **Work and acceptance.** Show amounts, terms, proof expiry and a camera-free paste path. Scanning alone never sends money. Confirmation names the worker and exact amount. Disable duplicate taps while keeping the request ID accessible.
4. **History and dispute review.** Show one receipt per transfer, time, contract, milestone and result. Mark the hold visibly. Require a resolution reason and preview its destination.
5. **Reliability.** Display live versus stale data, last checked time, observed endpoints, retries, operation ID, ledger discrepancies and elapsed time. Never render unavailable metrics as zero.

## Definition of done

Demonstrate R1–R7 from a fresh fixture, export redacted receipts and test evidence, and disclose skipped scenarios. Zero duplicate settlements, missing acknowledged transfers, negative balances and reconciliation violations are hard gates. Recovery within 15 seconds is a stretch target measured as defined in the test plan. One laptop models process failure only. A whole-machine outage takes the lab down.

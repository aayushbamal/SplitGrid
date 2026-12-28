# SplitGrid | HTTP API contract

**v1.0 · Base path `/api/v1` · JSON · All money is simulated**

The browser calls the same-origin Next.js proxy. Local example base URL is `http://localhost:3000/api/v1`. Server responses use `Cache-Control: no-store`. Require `Content-Type: application/json` on POST and `Authorization: Bearer <accessToken>` except login. Generate an independent `X-Request-Id` per HTTP attempt and echo it. UUIDs use canonical text, timestamps use RFC 3339 UTC and money uses integer paise. Reject floats, exponent notation for amounts, unknown fields and duplicate JSON keys. Currency is always INR.

## Operation identity

Every POST marked **K** requires `Idempotency-Key` containing a client-generated UUID v4. It equals operationId in the receipt. Use a new key for each new intent and the original key for every replay. Scope is the authenticated actor across all routes. A matching replay returns the original success status and body plus `Idempotency-Replayed: true`. Recheck access and compare the stored fingerprint before current business state. A reused committed key with different parameters returns 409 KEY_REUSED. Failed transactions leave no committed key. Never deliberately repurpose an attempted key.

## Routes and inputs

All paths below are relative to the base. C = owning client, W = assigned worker, A = admin, U = authenticated user. A nonparticipant receives 404 for another party's contract. Resource ownership is checked on the server.

| Method and path | Actor | Input fields | Success |
|---|---|---|---|
| POST /auth/login | Public | email, password | 200 Session |
| GET /accounts/me | C or W | None | 200 Wallet |
| POST /contracts | C | K · CreateContract | 201 Receipt |
| GET /contracts | C or W | Pagination | 200 Page of Contract |
| GET /contracts/{id} | C, W or A reviewing a linked case | None | 200 Contract |
| POST /contracts/{id}/accept | W | K · {} | 200 Receipt |
| POST /contracts/{id}/fund | C | K · {} | 200 Receipt with FUND |
| POST /milestones/{id}/submit | W | K · {} | 200 Receipt |
| POST /milestones/{id}/proof/qr | W | {} | 201 Proof |
| POST /milestones/{id}/verify | C | K · token, confirmed=true | 200 Receipt with RELEASE |
| POST /milestones/{id}/dispute | C or W | K · reason, details | 201 Receipt with disputeId |
| GET /disputes | A | status, pagination | 200 Page of Dispute |
| POST /disputes/{id}/resolve | A | K · decision, resolutionNote | 200 Receipt with RELEASE or REFUND |
| GET /transactions | C, W or A | contractId optional, pagination | 200 Page of Transfer |
| GET /operations/{id} | U, own key only | None | 200 Operation |
| GET /admin/metrics | A | None | 200 Metrics |
| GET /admin/reconciliation | A | None | 200 Report or 503 REPORT_UNAVAILABLE |

QR issuance rotates the previous outstanding code. Never replay issuance as a financial request. There is no separate release endpoint. Successful confirmation immediately posts the release. A disputed milestone can settle only through admin resolution. A client cannot set the transfer amount during verification. For a new verification key check the SUBMITTED state before validating proof. This distinguishes a completed milestone (409) from an invalid token for a still-open submission (422).

### Validation

- Login uses normalized lowercase email, up to 254 characters, and a password of 1–128 characters. Credentials are seeded. Admin creation is unavailable.
- CreateContract requires workerId for an enabled worker, trimmed title of 1–100 characters, totalMinor from 1 to 100000000, and 1–10 ordered milestones. Each contains amountMinor in that range, criteria of 1–500 trimmed characters and a future dueAt. The exact sum must equal totalMinor. Position starts at 1. Generate future dates relative to the fixture clock when reusing the sample. Dates are display information. Validate relative dates on first execution only.
- Proof token is 32 random bytes encoded as 43 base64url characters without padding. Require boolean confirmed equal to true. Proof expires after 120 seconds. Generate a fresh proof after an expired or lost code. No browser storage of the token.
- Dispute reason is MISSING_ITEMS, QUALITY or OTHER. Details and resolutionNote each require 1–500 trimmed characters. Decisions are RELEASE or REFUND. Queue mapping follows the [PRD](PRD.md).
- Page query parameters are limit (default 20, maximum 100) and optional opaque cursor. Sort newest first by creation time then UUID descending. Validate scope and filters on every page. Dispute status is OPEN or RESOLVED, default OPEN. Set request size limit to 32 KiB.

## Response types

In the following notation `?` means the property is omitted if inapplicable. IDs are UUID strings. Instant means a UTC timestamp. Status values follow the [state table](PRD.md).

```text
Session   {accessToken:string, expiresAt:Instant, userId:UUID, role:CLIENT|WORKER|ADMIN}
Wallet    {accountId:UUID, balanceMinor:integer, currency:"INR"}
Page<T>   {items:T[], nextCursor:string|null}
Contract  {id, clientId, workerId, title, status, totalMinor, escrowMinor,
           createdAt, milestones:Milestone[]}
Milestone {id, position, criteria, amountMinor, dueAt, status, disputeId?}
Proof     {milestoneId, token, expiresAt}
Receipt   {operationId, contractId, contractStatus, milestoneId?, milestoneStatus?,
           disputeId?, transactionId?, kind?, amountMinor?, recordedAt}
Operation {operationId, state:"COMMITTED", originalStatus:200|201, receipt:Receipt}
Transfer  {transactionId, contractId, milestoneId?, kind:FUND|RELEASE|REFUND,
           amountMinor, createdAt}
Dispute   {id, contractId, milestoneId, reason, details, queue, status,
           openedAt, decision?, resolutionNote?, resolvedAt?}
Metrics   {observedAt, endpoints:[{name,reachable}], retries, replays, unknownOutcomes}
Report    {checkedAt, violationCount, counts:{Q1,Q2,Q3,Q4,Q5,Q6}}
Error     {code, message, requestId, operationId?, retryable}
```

Receipt always identifies the contract and its status at commit. Include milestone fields on milestone and dispute commands. Include disputeId on opening and resolving. Include transactionId, kind and amountMinor together only for financial movements. Never include raw proof in a receipt. Refetch the current contract after replay because an old receipt is historical. Party transaction lists include transfers on shared contracts, without private wallet balances. Metrics are observations and never authorize a payout.

## Example exchange

Login in two isolated browser profiles. Use a new idempotency key when creating the contract. The UUIDs below illustrate one possible run. Capture returned IDs at runtime.

```json
{
  "workerId": "00000000-0000-4000-8000-000000000002",
  "title": "Market delivery",
  "totalMinor": 1000000,
  "milestones": [
    {"amountMinor":300000,"criteria":"Receive 30 sealed crates","dueAt":"2030-01-02T10:00:00Z"},
    {"amountMinor":400000,"criteria":"Receive 40 sealed crates","dueAt":"2030-01-03T10:00:00Z"},
    {"amountMinor":300000,"criteria":"Receive 30 sealed crates","dueAt":"2030-01-04T10:00:00Z"}
  ]
}
```

Read the contract to get ordered milestone IDs. As worker accept, as client fund, then as worker submit M1 and issue its proof. Confirm M1 in the client view. Repeat submission and proof issuance for M2. The example token below is illustrative and will fail verification against a running fixture. Use the returned Proof value.

```http
POST /api/v1/milestones/22222222-2222-4222-8222-222222222222/verify HTTP/1.1
Authorization: Bearer <client-access-token>
Content-Type: application/json
Idempotency-Key: 44444444-4444-4444-8444-444444444444

{"token":"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ","confirmed":true}
```

Successful M2 confirmation returns HTTP 200 with this shape.

```json
{
  "operationId":"44444444-4444-4444-8444-444444444444",
  "contractId":"11111111-1111-4111-8111-111111111111",
  "contractStatus":"ACTIVE",
  "milestoneId":"22222222-2222-4222-8222-222222222222",
  "milestoneStatus":"RELEASED",
  "transactionId":"55555555-5555-4555-8555-555555555555",
  "kind":"RELEASE",
  "amountMinor":400000,
  "recordedAt":"2030-01-03T09:45:00Z"
}
```

If the response disappears, query `GET /api/v1/operations/44444444-4444-4444-8444-444444444444` using the same client. A 200 wraps the original receipt. A 404 only indicates that no committed row is visible to this actor at this instant.

## Error and recovery contract

| HTTP | Code | Client action |
|---|---|---|
| 400 | INVALID_INPUT, KEY_REQUIRED | Correct the request before submitting. |
| 401 | AUTH_REQUIRED | Reauthenticate as the original user and check any pending key. |
| 403 | FORBIDDEN | Hide the unavailable action. |
| 404 | NOT_FOUND, OPERATION_NOT_VISIBLE | Check resource scope. For operation lookup, follow recovery below. |
| 409 | KEY_REUSED, STATE_CONFLICT, INSUFFICIENT_FUNDS | Refresh history and state. Never generate a replacement key automatically. |
| 422 | PROOF_INVALID | Request fresh proof if the milestone is still SUBMITTED. |
| 429 | RATE_LIMITED | Respect Retry-After and retain the operation key. |
| 503 | RETRY_LATER, UNKNOWN_OUTCOME, REPORT_UNAVAILABLE | Keep any financial action pending and check its operation ID. Mark missing reports unavailable. |
| 500 | INTERNAL_ERROR | Show the request ID. Resolve the key before any further payment action. |

```json
{"code":"UNKNOWN_OUTCOME","message":"Check payment status before retrying.",
 "requestId":"66666666-6666-4666-8666-666666666666",
 "operationId":"44444444-4444-4444-8444-444444444444","retryable":true}
```

Set retryable true for 429, 503 and OPERATION_NOT_VISIBLE. It permits recovery checks or an identical replay. Poll at 1, 2, 4 and then 5-second intervals for at most 30 seconds. Suspend while offline. After a missing lookup, replay the identical in-memory request at most once automatically within that window. After refresh, recover by key and refreshed contract first. Never reconstruct a lost token. If no receipt appears, leave a manual check and require explicit confirmation of a new intent after checking the current state. Never show a timeout as “paid” or “failed”. See [architecture](ARCHITECTURE.md) for server retry limits.

## Contract verification

Generate OpenAPI from the controller DTOs, include both success and error branches, and compare all route signatures with this table in CI. Keep sample payloads in contract tests. UI mocks must preserve original receipt values on replay and must never appear as live demo data.

## V3 Extension · Pluggable `verificationMode` & `SHIPPED_PARCEL` Routes

All existing routes above remain backward-compatible (`verificationMode` defaults to `IN_PERSON_QR` when omitted on `POST /api/v1/contracts`).

| Method & Path | Role / Auth | K | Purpose |
|---|---|---|---|
| `POST /api/v1/milestones/{id}/ship` | `WORKER` | Yes | Dispatch a `PENDING` `SHIPPED_PARCEL` milestone (`{courierName, trackingNumber, dispatchNote?}`) → `IN_TRANSIT`. Uses the immutable `inspectionWindowSeconds` locked in the contract terms (never worker-supplied). |
| `POST /api/v1/milestones/{id}/courier-event` | `ADMIN` | Yes | Record simulated lab courier event (`{eventId, status: DELIVERED\|LOST\|RTO}`). `DELIVERED` moves `IN_TRANSIT` → `DELIVERED_PENDING_INSPECTION` and starts the inspection timer; `LOST`/`RTO` keeps `IN_TRANSIT` and blocks auto-release. |
| `POST /api/v1/milestones/{id}/confirm-delivery` | `CLIENT` | Yes | Explicitly confirm a `DELIVERED_PENDING_INSPECTION` parcel (`{confirmed:true}`, no QR required) → `RELEASED` (`CLIENT_CONFIRM`). |
| `POST /api/v1/webhooks/courier` | HMAC-SHA256 (`X-Courier-Signature: sha256=<hex>`) | Auto | External Shiprocket/AfterShip-style courier feed (`{eventId, milestoneId, trackingNumber, status}`). Rate-limited per source IP (`RATE_LIMIT_WEBHOOK_PER_MIN`, default `60/min`) before signature verification; fail-closed (`503`) if `COURIER_WEBHOOK_SECRET` is unset; deterministic idempotency key from `eventId`. |

`MilestoneInput` accepts optional `inspectionWindowSeconds` strictly on `SHIPPED_PARCEL` milestones (default `172800`s / 48h, safe minimum `86400`s / 24h unless `SHIPMENT_ALLOW_SHORT_INSPECTION=true` is explicitly enabled on an isolated lab backend). `MilestoneResponse` adds `verificationMode` (`IN_PERSON_QR` \| `SHIPPED_PARCEL`), optional locked `inspectionWindowSeconds`, and optional `shipment` (`courierName`, `trackingNumber`, `dispatchNote`, `deliveryStatus`, `dispatchedAt`, `deliveredAt`, `inspectionExpiresAt`, `inspectionWindowSeconds`, `confirmedAt`, `releaseSource`).

Disputes (`POST /api/v1/milestones/{id}/dispute`) now accept `SUBMITTED`, `IN_TRANSIT`, or `DELIVERED_PENDING_INSPECTION` milestones. QR routes (`/submit`, `/proof/qr`, `/verify`) reject `SHIPPED_PARCEL` milestones with `409 STATE_CONFLICT`.

An optional background worker (`InspectionAutoReleaseWorker`) polls expired `DELIVERED_PENDING_INSPECTION` milestones in bounded batches (`LIMIT 10`, continuing past any row that defers or fails to avoid head-of-line blocking) and releases funds once `inspection_expires_at <= clock_timestamp()` using the disabled internal `system@splitgrid.internal` actor and a deterministic per-milestone operation key (`releaseSource = AUTO_RELEASE`).

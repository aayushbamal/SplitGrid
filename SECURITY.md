# SplitGrid | Security and privacy

**v1.0 · Local, synthetic demonstration only**

The assets are seeded wallet balances, contract terms, proof tokens, login secrets, operation records and control of the Docker host. Treat every browser, QR, uploaded instruction and external tool result as untrusted input. Preserve the boundaries in [architecture](ARCHITECTURE.md) and the [API](API_SPECIFICATION.md).

## Identity and authorization

Seed `client@example.test`, `worker@example.test`, `admin@example.test` and `other@example.test`. Generate distinct credentials at setup, keep them outside Git and use a Spring Security adaptive password encoder such as Argon2id. Configure a supported provider and test password verification. Disable public sign-up. Login failures use one generic response. Limit failed logins to five per minute per account and source in the demo. Use separate bounded proof and financial limits, initially 20 and 120 per minute per actor respectively. Document any test-only overrides.

Issue short-lived signed access JWTs, with a 15-minute lifetime, issuer `splitgrid-lab`, audience `splitgrid-api` and UUID subject. Use a maintained Spring Security encoder and decoder with an explicit algorithm allowlist, trusted local signing material and checks on signature, issuer, audience, expiry and time bounds. Reject unknown keys and disabled accounts. Load role and ownership server-side. Never accept role, source account or destination from the request. Store bearer tokens in memory and require login after refresh. Use isolated browser profiles during the demo.

| Request | Required check | Abuse case to reject |
|---|---|---|
| Create and fund | Enabled CLIENT, owns contract, valid worker | Funding someone else's agreement |
| Accept, submit, generate QR | Assigned WORKER, valid state | Worker presenting proof for another contract |
| Verify | Owning CLIENT, confirmed amount shown, valid token | Worker self-approval or swapped milestone |
| Dispute | Either named party, SUBMITTED | Disputing a released payment |
| Resolve | ADMIN, OPEN case, reason and valid decision | Changing a closed case or arbitrary amount |
| Read receipt | Same actor as operation, valid access | Guessing another account's key |
| Admin reports | ADMIN, read-only | Exposing Docker controls or raw secrets |

Deny by default. Resolve ownership through the stored contract for every path, including nested IDs, history filters and replay. Return 404 on inaccessible objects and 403 for a prohibited role. Use prepared statements and allowlist ordering fields. Route writes only through guarded application commands.

## Proof lifecycle

1. Generate 32 bytes with Java SecureRandom, base64url encode without padding, store only SHA-256 of the exact encoded value and set expiry from database time plus 120 seconds. Keep the raw token in memory for the QR and paste fallback. Scanner accepts this token format only. Never navigate to scanned URLs.
2. Render the server-fetched contract title, worker, amount and criteria. Require an explicit client click before POST verify. Treat proof as the worker's challenge and confirmation as the client's assertion of acceptance. Neither establishes physical delivery independently.
3. Lock the contract and milestone and atomically consume the matching unused, unrevoked proof before posting. Evaluate expiry using current database time after acquiring locks. Use the same evaluation instant for consumed_at. On any rollback, consumption rolls back too. Rotation invalidates the previous digest. Opening a dispute revokes outstanding proof.
4. Redact submitted tokens from logs, telemetry, alerts, URLs, fixtures, screenshots, command history and error bodies. Disable recording during actual token entry. A new key using a consumed token is denied. A valid same-key replay returns its existing sanitized receipt.

## Runtime controls

- Serve UI and API from one origin. Use authorization headers without ambient authentication cookies. Disable cross-origin requests by default. If cookie-based auth is introduced, add CSRF defenses and retest. Use loopback HTTP only in the isolated local lab. Require TLS and a new deployment review before remote use.
- Escape dispute text and criteria as text. Keep a restrictive Content Security Policy, no third-party analytics and no camera access until requested. Stop media tracks after scanning. Provide keyboard and paste input.
- In P1 keep only actor ID, operation ID, resource ID, command type and timestamp for optional IndexedDB recovery. Partition by user, purge completed references and expire abandoned references after 24 hours. Clear local references on explicit sign-out. Keep server receipts for the fixture lifetime. Never auto-submit a new payout after login.
- Separate the database owner, setup role and runtime user. Revoke public schema creation and unnecessary privileges. Runtime needs SELECT on relevant tables, INSERT on contract, account, proof, posting, claim, audit and report tables, and column-specific UPDATE on balances, state, proof, dispute and receipt fields. Allow runtime creation of zero-opening escrow rows only through the contract command. Seed wallet creation is a separate setup action. Permit only the necessary outbox writes if enabled. Deny DELETE, DDL and ledger/audit UPDATE. Test these grants with the actual runtime identity. Database administrators can still modify the lab.
- Keep environment secrets in an ignored local file or secret mount with restrictive permissions. Never put secrets in NEXT_PUBLIC variables, frontend bundles or Compose logs. Keep YSQL authentication enabled, ensure runtime sessions cannot use owner credentials, and test a wrong password. Do not expose management ports on a LAN.
- Record request ID, actor ID, operation ID, action, outcome, duration, retry count and sanitized SQLSTATE. Keep successful audit events in the business transaction. Emit failed authorization and failure observations separately after rollback. Avoid free text, full request bodies and credentials. Limit demo artifacts to redacted data and remove them after judging.

## Fault injection and response

Restrict scripts to the local `splitgrid-lab` project with explicit services `yb1`, `yb2` and `yb3`. Verify the Docker context and project labels before every run. Do not mount a Docker socket in the app. Provide no arbitrary command endpoint. Compile deterministic pause and response-loss hooks only into a local chaos test build. Make them one-shot, time-limited and bound to a designated fixture. Network input cannot activate them.

On an unexpected discrepancy, stop the workload and disable financial writes in the lab, retain sanitized IDs and collect a consistent snapshot. Recover connectivity, run Q1–Q6 and compare acknowledged receipts. Do not patch balances or replay commands with fresh keys. If a secret leaks, disable the affected credential, rotate it, invalidate sessions and sanitize logs before resuming.

[Security tests](TEST_PLAN.md) cover authorization, replay and failure behavior. [Contributor guidelines](AGENTS.md) govern tool access and verification hygiene. External guidance includes the [OWASP REST Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html) and [OWASP Password Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html).

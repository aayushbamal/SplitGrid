# SplitGrid — Troubleshooting Guide (TROUBLESHOOTING.md)

## Windows PowerShell: `npm.ps1 cannot be loaded because running scripts is disabled`
Use `npm.cmd` and `npx.cmd` instead of `npm` / `npx` in Windows PowerShell 5.1, or run commands inside Ubuntu WSL2 / Git Bash.

## `docker compose` Subnet Collision
If `172.29.0.0/24` collides with a VPN or WSL interface, update `LAB_SUBNET`, `YB1_IP`, `YB2_IP`, `YB3_IP`, `API_IP`, and `WEB_IP` together in `infrastructure/.env` before creating the network.

## YugabyteDB Node Startup Failure or OOM on 16 GB Laptop
1. Check per-container status and logs:
   ```bash
   docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml ps --all
   docker compose --project-name splitgrid-lab --env-file infrastructure/.env -f infrastructure/compose.yaml logs yb1 --tail=80
   ```
2. Check if Docker killed a process with exit code `137` (OOM). Close browsers/IDE extensions and disable the optional `monitoring` profile.
3. Never delete volumes as a retry mechanism when testing durability.

## `Flyway validation failed` on API Startup
- Ensure `migrate` ran before `api` and `bash infrastructure/scripts/apply-grants.sh` granted `SELECT ON TABLE flyway_schema_history TO sg_app`.
- Confirm `V1__core.sql` and `V2__notifications.sql` were not altered after migration.

## `Seed` Aborts with `nonempty database does not match intended seed`
By design (`DATABASE_SCHEMA.md`), `SeedCommand` never resets or tops up a used wallet. For a fresh judging rehearsal, spin up a clean disposable database volume rather than patching balances.

## `UNKNOWN_OUTCOME` / `RETRY_LATER` After Payment Confirm
1. **Do NOT generate a new payment key.**
2. Navigate to `/recovery` (or call `GET /api/v1/operations/{operationId}` as the same actor).
3. If `200 COMMITTED`, refresh the contract to display authoritative balances.
4. If `404 OPERATION_NOT_VISIBLE`, remember absence at one instant does not prove failure. Keep the original key and use manual check or one safe in-memory replay of the identical payload.

## Lost or Stopped Node After Chaos Test
```bash
EXPECTED_CONTEXT="$(docker context show)" bash chaos/restore-cluster.sh
EXPECTED_CONTEXT="$(docker context show)" bash chaos/verify-cluster.sh
```
Wait until `yb_servers()` shows all 3 members and reconciliation `Q1–Q6` returns `0` before starting another trial.

## Proof QR Shows `PROOF_INVALID` (422) vs `STATE_CONFLICT` (409)
- `422 PROOF_INVALID`: Milestone is still `SUBMITTED`, but token expired (120s), was rotated, or belongs to a different milestone. Worker must click **Rotate proof code**.
- `409 STATE_CONFLICT`: Milestone already settled or disputed. Refresh contract state first; never pay again.

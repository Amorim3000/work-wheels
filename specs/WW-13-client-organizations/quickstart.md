> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-06, XD-07 (PO); WW-105 capacity contract.

# WW-13 — Quickstart for reviewers (after implementation)

Read-only guidance; nothing here modifies the repository or a shared environment. Commands that start or reset stacks are in CONTRIBUTING.md and are run by the implementer.

1. **Read the decisions first:** spec.md ("The staged setup flow", the AC rewording table, the XD-07 quota consequence) and review-questions.md (Outcome blocks).
2. **Evidence to look for in the PR handoff** (qa/handoff-contract.md): results of `make test`, `make integration`, `make frontend-build`, `make e2e`, with counts; the Cucumber report for `@REQ_WW-13`; the concurrency IT runs (repetitions, zero double allocations, F ≤ C after every mixed run).
3. **Code review pointers:**
   - Allocation lives in `fleet`; no `organization` class imports `fleet` (ArchitectureTest).
   - `HubCapacity.admitAllocation` is called before any vehicle is locked or updated, in the same transaction; no own counter of allocated vehicles.
   - Vehicles are locked with plain `ORDER BY id LIMIT k FOR UPDATE` (no subquery or CTE around the limit); check that concurrency test 5 passed (no false shortage).
   - The update bumps `version`, checks the row count, and does not touch state, `active` or `current_hub_id`.
   - The new route is gated to `FLEET_MANAGER`; refusals use the codes in the contract (409/422/404).
4. **Manual check in a dev stack (read-only observation):** as Fleet Manager, create "Acme" and try to allocate 1 → refused (`HUB_CAPACITY_BELOW_FLEET`, no hubs). Register hubs of 8 + 4 (WW-105, C = 12); with at least 10 eligible vehicles, allocate 9 → accepted silently (4 × 9 = 36 ≤ 3 × 12 = 36); on a fresh organization with the same hubs, allocate 10 → accepted with `HUB_MARGIN_LOW` (40 > 36); then allocate 3 more → `HUB_CAPACITY_BELOW_FLEET` (13 > 12). Ask for more than the eligible vehicles → message shows the available number, nothing allocated. Invite the first `CLIENT_MANAGER`. Sign in as a client manager of another organization → "Acme" and its vehicles are not visible. Note: Acme's General quota is 0 until raised (XD-07).

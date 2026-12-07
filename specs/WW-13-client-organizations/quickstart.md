> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-13 — Quickstart for reviewers (after implementation)

Read-only guidance; nothing here modifies the repository or a shared environment. Commands that start or reset stacks are in CONTRIBUTING.md and are run by the implementer, not by this document.

1. **Read the decisions first:** review-questions.md RQ-1 (order with hubs) and RQ-4 (administrator). The scenarios below assume they are answered.
2. **Evidence to look for in the PR handoff** (qa/handoff-contract.md): results of `make test`, `make integration`, `make frontend-build`, `make e2e`, with counts; the Cucumber report for `@REQ_WW-13`; the concurrency IT output (number of repetitions, zero double allocations).
3. **Code review pointers:**
   - The allocation update bumps `version` and checks the row count (plan, R2).
   - The BR23 call is the WW-105 one, inside the same transaction, with the same lock as capacity changes (F12).
   - No SQL from the organization module touches `vehicle` directly (ArchitectureTest still passes).
   - `POST`/new routes are gated to `FLEET_MANAGER` in SecurityConfiguration.
4. **Manual check in a dev stack (read-only observation):** as Fleet Manager, create an organization asking for more vehicles than available → message shows the available number and the organization list is unchanged (or per RQ-5); create one within supply and capacity → the vehicle list for that organization shows exactly k vehicles; sign in as a client manager of another organization → the new organization and its vehicles are not visible.

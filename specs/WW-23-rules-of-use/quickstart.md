> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Quickstart: how a reviewer will verify WW-23 (after implementation)

Planned steps; nothing has been run. Nothing here modifies the repository or a shared environment. Run in the WW-23 worktree, with its own stack (`WW_BASE_PROJECT` in `app/.env`).

1. **Checks:** `make test` (unit, ArchUnit, defaults test), `make integration` (RLS two-tenant, lock contract, Cucumber `@REQ_WW-23`), `make frontend-build`, `make e2e` (Playwright + axe). Record PASS/FAIL per command in the handoff.
2. **Defaults:** as a client manager of a synthetic organization, `GET /api/v1/organizations/{orgId}/rules` → 120 / 20 / 10 / 15, deposit 1000 cents EUR, version 1.
3. **Quota, eligibility, hub rule capacity, isolation:** read the Cucumber report of `make integration` for the `@REQ_WW-23` scenarios (quota F saved / F + 1 refused with 409 `QUOTA_ABOVE_ALLOCATION`; effective quota shown when F drops; restricted type absent from the allowed set; rule capacity P + 1 refused with 409 `RULE_CAPACITY_ABOVE_PHYSICAL`; below occupancy refused with 409 `HUB_CAPACITY_BELOW_OCCUPANCY`; margin warning `HUB_MARGIN_LOW`; another organization's manager gets 404 with no data; an employee gets 403). The tests create their own throwaway data in Testcontainers, so the reviewer changes nothing.
4. **Isolation by hand (read-only):** `GET` the rules of organization A as a client manager of organization B → 404 with no data.
5. **Screen:** open the rules page as a client manager and check the axe report from `make e2e`; do not save changes on a shared environment.
6. **Contract for WW-30:** read `organization/api/UseRulesApi.java` against [contracts/organization-api-rules-and-quota.md](contracts/organization-api-rules-and-quota.md); the lock test in `make integration` shows a waiting concurrent update.
7. **Pending decisions:** confirm each item listed as Pending PO approval in spec.md has an answer recorded before the related task was implemented.

The reviewer only reads (GET) and runs the test targets; no write request is part of this quickstart.

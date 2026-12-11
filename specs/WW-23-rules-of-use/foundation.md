# WW-23 foundation commits (prepared for WW-22, 2026-12-11)

This file tells the future WW-23 session what already exists on this branch, so it continues from it instead of redoing it. Nothing here is an approval: the spec and plan are still not approved (QA Manual §2.3), and the person responsible for the implementation authorized these prerequisites as a recorded process deviation.

## Why

WW-22's department creation needs `department.quota` and the initial-quota rule (WW-22 DEC-20, WW-23 T009). Both are WW-23's, so they were written here, on WW-23's branch, and WW-22 builds on top of them. WW-23 itself was **not** implemented.

## Integration order (stacked branches, XD-20)

```text
main ← WW-105-hubs (#109) ← WW-23-rules-of-use (#111) ← WW-86-account-foundation ← WW-22-departments (#110) ← WW-86-account-admin (#112, later)
```

Each branch merges the one below it (merge commits, never cherry-picks, so no commit exists twice). Each PR targets the branch below it, so its diff shows only its own story.

## What is done

| Commit | Content | Task |
| --- | --- | --- |
| `12d5b09` | merge of `WW-105-hubs` (hub migration V12, `HubOccupancy.vehiclesAllocatedTo`) | — |
| `49b53a1` | `V13__department_quota.sql`; `organization.api.DepartmentQuotaRule`; every `department` writer applies the rule (`Organizations.createClient`, `DevSeeder`, `seed/SyntheticDataLoader`, test fixtures); `FlywayUpgradeIT` backfill test as a non-superuser owner with a negative control | T008 (quota part only), T009a, T009 (General quota only) |

## Decisions taken here (engineering, for the WW-23 review)

- **Two migrations instead of one.** T008 planned a single `rules_of_use` migration. The quota part is now V13 on its own, so WW-22 could build on it; `use_rules` and `department_vehicle_type_restriction` (with `UNIQUE (id, organization_id)` on `department` for the composite key) go into a later WW-23 migration. Its number is chosen at rebase (XD-20); with the current stack it would be V16 or later, **or** the whole stack is renumbered when WW-23 is ready before WW-22.
- **The initial rule lives in `organization.api.DepartmentQuotaRule`**, not only in `organization.domain.QuotaPolicy`, because the synthetic seed is a composition package that may only use `organization.api` (XD-16). When T011 writes `QuotaPolicy`, it can delegate the initial value to it.
- **Seeds:** the synthetic loader creates departments after vehicles, so a seeded department starts with quota = F of its organization. The quota is not part of a seeded department's identity (a client manager changes it).

## What is still WW-23's (not started)

`QuotaPolicy` (T010–T011), `UseRulesApi`/`DepartmentQuotaQuery` (T003, T009b), `lockQuota`, `use_rules`, restrictions, endpoints, UI, the `use_rules` defaults row in `Organizations.createClient` (T009), everything else in `tasks.md`.

## Verification (local, 2026-12-11)

Full backend `mvn verify` on this branch (unit, integration, Cucumber; JaCoCo report skipped locally): 533 tests, 0 failures. `FlywayUpgradeIT` with the backfill's `SET LOCAL` removed: the new test fails with quotas 0, 0, 0 (negative control), then passes with it restored.

# WW-23 foundation commits (prepared for WW-22, 2026-12-11) and migration numbering (2026-12-12)

This file tells the future WW-23 session what already exists on this branch, so it continues from it instead of redoing it. Nothing here is an approval: the spec and plan are still not approved (QA Manual §2.3), and the person responsible for the implementation authorized these prerequisites as a recorded process deviation.

## Why

WW-22's department creation needs `department.quota` and the initial-quota rule (WW-22 DEC-20, WW-23 T009). Both are WW-23's, so they were written here, on WW-23's branch, and WW-22 builds on top of them. WW-23 itself was **not** implemented then; it was implemented on 2026-12-12 on top of this foundation (see [handoff.md](handoff.md)).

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

- **Two migrations instead of one.** T008 planned a single `rules_of_use` migration. The quota part is now V13 on its own, so WW-22 could build on it; `use_rules` and `department_vehicle_type_restriction` (with `UNIQUE (id, organization_id)` on `department` for the composite key) go into a later WW-23 migration. Resolved on 2026-12-12, see "Migration numbering" below: it is `V14__rules_of_use.sql`.
- **The initial rule lives in `organization.api.DepartmentQuotaRule`**, not only in `organization.domain.QuotaPolicy`, because the synthetic seed is a composition package that may only use `organization.api` (XD-16). When T011 writes `QuotaPolicy`, it can delegate the initial value to it.
- **Seeds:** the synthetic loader creates departments after vehicles, so a seeded department starts with quota = F of its organization. The quota is not part of a seeded department's identity (a client manager changes it).

## What came after (2026-12-12)

The rest of WW-23 (`QuotaPolicy`, `UseRulesApi`, `DepartmentQuotaQuery`, `use_rules`, restrictions, endpoints, UI) is implemented on this branch; [tasks.md](tasks.md) marks what is done and [handoff.md](handoff.md) has the evidence.

## Migration numbering (2026-12-12)

Before WW-23's second migration, the stack used V12 (WW-105), V13 (this foundation), V14 (`account`, WW-86 foundation, #120) and V15 (WW-22, #110). V9–V11 are taken by other open PRs (#84, WW-35, #119). None of V12–V15 has been applied to a shared environment: the only deployment (`promote.yml`, demo) runs by hand from releases of `main`, and the e2e stack is recreated on every run.

To keep each branch's migrations in increasing order along the stack (`main ← #109 ← #111 ← #120 ← #110`), with no `outOfOrder`:

| Version | Migration | Branch |
| --- | --- | --- |
| V12 | `hubs` | WW-105 (#109) |
| V13 | `department_quota` | WW-23 (#111), foundation |
| **V14** | **`rules_of_use`** | **WW-23 (#111)** |
| V15 (was V14) | `account` | WW-86 foundation (#120), renamed there when WW-23 is merged in |
| V16 (was V15) | `organization_tables_rls_and_department_name` | WW-22 (#110), renamed there when the foundation is merged in |

The renames happen on the owning branches, in the merge that brings the lower story in, so no file is renamed after it reached a shared database. A local database migrated with the old numbers needs `make reset` (Flyway would see a different script under the same version).

## Verification (local, 2026-12-11)

Full backend `mvn verify` on this branch (unit, integration, Cucumber; JaCoCo report skipped locally): 533 tests, 0 failures. `FlywayUpgradeIT` with the backfill's `SET LOCAL` removed: the new test fails with quotas 0, 0, 0 (negative control), then passes with it restored.

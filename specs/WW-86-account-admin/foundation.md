# WW-86 foundation commits (prepared for WW-22, 2026-12-11)

This file tells the future WW-86 session what already exists, so it continues from it instead of redoing it. Nothing here is an approval: the WW-86 spec and plan are still not approved (QA Manual §2.3); the person responsible for the implementation authorized these prerequisites as a recorded process deviation.

## Why a separate branch

WW-22 needs the `account` table first (it is the first lock of placement, role changes and the last-Client-Manager guard, XD-17), but the rest of WW-86 (role endpoint, deactivation) needs WW-22's shared membership service. Putting the foundation on `WW-86-account-admin` would make that branch both below and above WW-22, a cycle. So:

```text
main ← WW-105-hubs (#109) ← WW-23-rules-of-use (#111) ← WW-86-account-foundation (this branch) ← WW-22-departments (#110) ← WW-86-account-admin (#112, later)
```

When the WW-86 session starts, it merges `WW-22-departments` (which contains this commit) into `WW-86-account-admin` and continues there. No commit is copied; this file comes along with the merge.

## What is done

| Commit | Content | WW-86 task |
| --- | --- | --- |
| `91a9294` | `V14__account.sql` (renamed **V15** on 2026-12-12, see below): `account` with every column of `data-model.md`, backfill of one `ACTIVE` account per membership subject under `SET LOCAL app.cross_organization = 'on'`, `fk_membership_account`; account created by invitation binding, ADMIN provisioning and the development seed | the migration and "new accounts created by provisioning" of plan.md § account |

## Decisions taken here (engineering, for the WW-86 review)

- **`fk_membership_account` (new, not in the data model):** a membership cannot exist without its account, so the XD-17 lock target always exists and WW-22 never has to invent one.
- **`ck_account_deactivation`:** `DEACTIVATED` ⇔ `deactivated_at` set.
- **Profile columns stay `NULL`:** `email` and `display_name` are not filled at provisioning, because their origin is review question Q16. WW-22's member list shows `null` until then (DEC-16).
- Number: first V14, after V12 (WW-105) and V13 (WW-23 quota). On 2026-12-12 WW-23 took V14 for `rules_of_use`, so this migration became **`V15__account.sql`** in the merge of WW-23 into this branch (decision and reasoning in `specs/WW-23-rules-of-use/foundation.md`, "Migration numbering"). It had never been applied to a shared environment; a local database migrated with the old number needs `make reset`. V9–V11 are used by open PRs of other developers. Check again against `main` before integration (XD-20).

## What is still WW-86's (not started)

The role gate (local memberships as the authority, account check before provisioning, ADMIN auto-provisioning only without an account row), `findBySubject` hiding deactivated accounts, the admin list, `PUT /api/v1/admin/accounts/{subject}/roles` over WW-22's shared service, deactivation (calls WW-22's last-Client-Manager guard), Authentik synchronization, UI.

## Verification (local, 2026-12-11)

Full backend `mvn verify` on this branch (unit, integration, Cucumber; JaCoCo report skipped locally): 536 tests, 0 failures.

# WW-23 test design (independent, 2026-12-11)

These tests were designed by an independent agent from the requirements, before anything was implemented. Nothing here has been run. The design waits for the human approval of `spec.md` and `plan.md` (QA Manual §2.3).

| File | What it holds |
| --- | --- |
| [WW-23.feature](WW-23.feature) | Cucumber scenarios for AC1–AC6; `@pending_po` scenarios for XD-07 (effective quota, initial quota), RQ-08 (deny-list) and RQ-05 (deposit); `@needs_<story>` scenarios that trace the parts of AC2, AC3 and AC5 that only WW-29/WW-30 can prove |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 10 concurrency cases (C-1..C-10) and 6 isolation cases (I-1..I-6) |

## Where the expected values come from

- **Defaults**: Table 3.1 approved parameters in the product baseline (120 min, 20 %, 10 min, 15 min, €10).
- **Quota**: BR2 "quota at most the organization's allocated vehicles" (F accepted, F + 1 refused); 0 accepted is a Reviewer decision (XD-07); codes from XD-14.
- **F**: XD-02 (every allocated vehicle, whatever its state).
- **Hub rule capacity**: Jira AC4, BR11, BR23 and the §3.2.4 example (60 vehicles: 80 / 79 / 70 / 60 / 59, A = 0.75), XD-03 for "0 only on an empty hub" and "clear → physical".
- **Technical domain of the four rules**: FR-007 (Engineering recommendation), not product limits.
- **Locks**: XD-17 and the published contract (quota change: organization share → department; rule capacity: organization → hub).

No value was taken from code.

Notation: `(none)` = no error code / no warnings / no restriction; `none` in a capacity column = no rule capacity stored; `(missing)` = field left out.

## Findings in the requirements

| # | Finding | Where | Effect on the tests |
| --- | --- | --- | --- |
| F-01 | **`eligibleTypes` for an unknown or other-tenant department is not specified, and the natural implementation fails open.** `rulesFor` and `quotaOf` return empty and `lockQuota` throws, but `eligibleTypes` returns a `Set`. Computed as "catalogue minus restrictions" under another organization's scope, RLS hides the restriction rows, so it returns **every** type. | `contracts/organization-api-rules-and-quota.md:45-50` | I-3 asserts it is neither the full catalogue nor A's set; the exact value (not-found exception, or `Optional`) must be decided. Today only callers in the department's own scope are expected (booking), but the contract should say it. |
| F-02 | **No database rule ties a restriction row's `organization_id` to its department's organization.** RLS checks only `organization_id`; foreign-key checks bypass RLS. A forgotten service check would let scope A write a row for B's department. | `data-model.md:41` | I-5 tests the API (404, no row) and a direct insert. Suggest a composite FK `(department_id, organization_id)` like WW-105's vehicle → hub. |
| F-03 | **Concurrent restriction updates have no lock or version.** XD-17 lists quota and rule-capacity locks but not the deny-list write; a replace-all PUT can interleave into a union or a duplicate-key `500`. | `contracts/rules-http-api.md:16`; XD-17 table | C-9 asserts "final set equals one submitted set, never a `500`". The developer picks the mechanism (department lock or version). |
| F-04 | **Multi-role callers are not covered by the matrix.** An account may hold `FLEET_MANAGER` and `CLIENT_MANAGER` (ADR 0016 amendment PR #67). AC6 refuses the fleet manager; it does not say what the client-manager role of the same account may do. | `spec.md:88`, `contracts/rules-http-api.md:7` | I-4 expects the client-manager membership to decide (200). Confirm. |
| F-05 | **AC2 "a value outside its limits is refused" has no product limits to test** (XD-21, RQ-01..RQ-04 open). | `spec.md:54`, `spec.md:126` | Only the technical domain is tested; no scenario invents limits. The AC2 boundary tests block on the PO. |
| F-06 | **What the rules PUT does with a `depositAmountCents` field is not stated** (ignored, or 422 for an unknown/non-editable field). | `contracts/rules-http-api.md:12` | The `@pending_po` deposit scenario asserts only that the stored deposit stays €10. |
| F-07 | **Read access to the hub rule capacity is inconsistent across specs.** WW-23 restricts reads of its values to the organization's client manager (RQ-12), but WW-105's hub resource returns `ruleCapacity` to employees and technicians of the organization. | `spec.md:147` vs WW-105 `contracts/hubs-rest-api.md:11,41` | No WW-23 test asserts that employees cannot see the rule capacity. Decide which spec gives way. |
| F-08 | **"A type added to the catalogue later is allowed until restricted" cannot be tested through the product.** The catalogue is a Java enum with no add operation. | `spec.md:132` | Unit test of the resolution function with a synthetic catalogue only. |
| F-09 | **US1 scenario 3 needs F to fall, but no I4 operation deallocates** except WW-91's removal confirmation. | `spec.md:42` | F changes are fixtures in the `@pending_po` effective-quota scenario. |

## Open questions for the PO / QA

1. XD-21: the allowed ranges of the four rules (F-05). Until then AC2 boundaries are untestable.
2. XD-07: confirm effective = min(configured, F), and the General-quota-0 consequence (options a/b).
3. RQ-08: confirm the deny-list semantics and remove the "Q10" reference from Jira AC3.
4. RQ-05: deposit not editable; and what the API does when a client sends it (F-06).
5. F-07: may employees and technicians see a hub's rule capacity (WW-105 view) or not (WW-23 RQ-12)?

## What cannot be tested until a dependency lands

| Dependency | What waits |
| --- | --- |
| WW-105 (hub table, `changeRuleCapacity`, F count port) | All of AC4; the F used by AC1 (until then a fixture count). C-2, C-5..C-8. |
| WW-22 (`department` RLS, department creation) | The RLS safety net for quotas (I-2); "a department created later starts with quota F". |
| WW-13 (allocation) | C-2 and C-8 end-to-end (contract-level variants possible once WW-105 lands). |
| WW-30 (booking) | AC5 (bookings untouched), AC2 second sentence (new bookings only), the refusal of new bookings above the quota (WW-110), last quota slot (WW-112). |
| WW-29 + WW-30 | AC3 end-to-end ("never sees or gets" the type). |
| WW-91 | Real deallocation for the effective-quota scenario. |
| PO (XD-21) | AC2 product-limit boundaries. |

The migration backfill (`department.quota = F`, with `SET LOCAL app.cross_organization = 'on'`) is checked by `FlywayUpgradeIT` with seeded vehicles: the backfilled quota must equal F and be non-zero (otherwise RLS hid the vehicles). It has no Jira AC and no Cucumber scenario.

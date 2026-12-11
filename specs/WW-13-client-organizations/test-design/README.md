# WW-13 test design (independent, 2026-12-11)

These tests were designed by an independent agent from the requirements, before anything was implemented. Nothing here has been run. The design waits for the human approval of `spec.md` and `plan.md` (QA Manual §2.3) and for the PO's answer on XD-06 (staged flow and AC rewording).

| File | What it holds |
| --- | --- |
| [WW-13.feature](WW-13.feature) | Cucumber scenarios for AC1–AC6 (staged wording) and BR23 on allocation, the literal Jira AC1 as a `@pending_po` scenario, XD-07 as a `@pending_po` scenario, and the optional double-submit guard as `@pending_contract` |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 9 concurrency cases (C-1..C-9) and 5 isolation cases (I-1..I-5) |

## Where the expected values come from

- **Numbers**: the spec's examples (C = 80, F = 50; 20 / 40 eligible; 2 eligible and 3 requested from Xray WW-15), with BR23 and A = 0.75 from the product baseline applied by hand: 0.75 × 80 = 60, so F = 60 is silent, 61 warns, 80 warns, 81 is refused.
- **F counts every allocated vehicle**: BR23 and XD-02.
- **Eligibility**: FR-004 (Reviewer decision) and FR-014 (PO decision in PR #84).
- **Codes**: XD-14 and `contracts/organization-allocation-api.md`; organization creation keeps today's codes.
- **Locks**: XD-17 (organization → advisory lock per vehicle → vehicles ascending).

No value was taken from code.

Notation: `(none)` = no error code / no warnings; `(missing)` = field left out; `(spaces)` / `(121 chars)` = generated strings.

## Findings in the requirements

| # | Finding | Where | Effect on the tests |
| --- | --- | --- | --- |
| F-01 | **The Jira AC1 cannot pass while BR23 holds.** A new organization has no hubs (C = 0), so creating it "with a vehicle count" is always refused. Known and pending (XD-06), repeated here because the literal scenario is expected to fail. | `spec.md:43`, `spec.md:50` | The literal AC1 is a `@pending_po` scenario; the staged scenarios carry `@AC1`. |
| F-02 | **Two definitions of "eligible".** FR-004 says "no organization and AVAILABLE"; FR-014 and the port contract add "no unresolved maintenance ticket". FR-004 reads as complete on its own. | `spec.md:119` vs `spec.md:129`, `contracts/fleet-allocation-port.md:25` | The tests use the union of both. Suggest FR-004 points to FR-014, so the `available` number in AC2 has one definition. |
| F-03 | **Organization creation answers 400 `INVALID_REQUEST`, every new operation 422 `VALIDATION_FAILED`.** AC4 "invalid input saves nothing" holds for both, but the API is inconsistent. Already escalated in the contract, not decided. | `contracts/organization-allocation-api.md:9`; XD-14 "Known gap" | The creation outline asserts today's 400. It changes if the team migrates the endpoint. |
| F-04 | **A requirement outcome is described as a design probe.** Test 5 "decides whether the optional re-pick is needed". The expected outcome is already fixed by FR-005 / SC-004 (refuse only if fewer than k are eligible). | `test-strategy.md:46` | C-5 asserts the requirement: no shortage while supply exists. If it fails, the implementation needs the re-pick. |
| F-05 | **ADMIN visibility worded two ways.** The proposed AC6 says ADMIN sees "only the organization names"; FR-011 says id, name, kind and default department. | `spec.md:57` vs `spec.md:126` | The test follows FR-011 (the requirement). The AC6 wording should match it before the PO approves it. |
| F-06 | **What a TECHNICIAN gets from `GET /organizations` is not stated.** FR-011 covers create/allocate (403) and client roles, not technicians. | `spec.md:126`, `contracts/organization-allocation-api.md:48` | Left as "today's behaviour" in I-2; no assertion. |

## Open questions for the PO / QA

1. XD-06: accept the staged flow and the AC1/AC2/AC3/AC6 rewording? Until then the literal AC1 scenario fails by design (F-01).
2. XD-07: does an allocation raise the General department's quota (option b) or not (option a)? The `@pending_po` scenario assumes (a).
3. QA: WW-15 is kept as the AC2 Test; the other criteria need new per-criterion Tests (titles in traceability.md).

## What cannot be tested until a dependency lands

| Dependency | What waits |
| --- | --- |
| WW-105 (capacity contract, hubs, `current_hub_id`) | Everything: WW-13 is blocked until `admitAllocation` and `HubOccupancy` are on main. Also C-4 and C-8. |
| WW-23 (rule capacity, quota column) | "The capacity used is the effective capacity" (until then rule capacity is a fixture value); the XD-07 quota scenario. |
| WW-116 tickets + `fleet.api.VehicleTicketGuard` implemented by maintenance | FR-014 scenario and C-7. |
| WW-22 (`organization` RLS) | The database safety net for "a client manager never sees another organization" (I-5). Until then only the explicit filter and the role gate are tested. |
| WW-91 (vehicle history) | The `ALLOCATED` history row written inside the allocation transaction is WW-91's test. |

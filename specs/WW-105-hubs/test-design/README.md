# WW-105 test design (independent, 2026-12-11)

These tests were designed by an independent agent from the requirements, before anything was implemented. Nothing here has been run. The design waits for the human approval of `spec.md` and `plan.md` (QA Manual §2.3). Once approved, the feature file moves to `app/backend/src/test/resources/features/` and each `@TEST_pending` gets its Xray key.

| File | What it holds |
| --- | --- |
| [WW-105.feature](WW-105.feature) | Cucumber scenarios for AC1–AC6 and the decided rules without their own AC (`@RULE_PLACEMENT`, `@RULE_TELEMETRY`, `@RULE_AUTHZ`), plus `@pending_po` scenarios for XD-04, XD-05 and the AC4 unknown-organization code |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 10 concurrency cases (C-1..C-10) with locks, interleavings, invariants and how to make them deterministic; 7 isolation cases (I-1..I-7) |

## Where the expected values come from

- **BR11 per hub**: Jira AC2 (capacity 5, a 6th refused), plus the 4 → 5 accepted case from spec.md Edge Cases.
- **BR23**: the Product Specification §3.2.4 example (60 vehicles: 80 / 79 / 70 / 60 / 59), A = 0.75 from the approved parameters in the product baseline, and the formula in BR23 / ADR 0011 / XD-01. The 79 and 60 rows are boundary values of the same rule.
- **F counts every allocated vehicle**: BR23 "allocated" and XD-02.
- **Effective vs physical capacity**: XD-03, FR-005, FR-007, FR-007a.
- **HTTP codes and the 404 rule**: ADR 0016 and XD-14; the role matrix from `contracts/hubs-rest-api.md`.
- **Locks**: XD-17 and `contracts/capacity-check.md` §5.
- **Field rules**: `contracts/hubs-rest-api.md` (engineering recommendations, labelled as such in the spec).

No value was taken from code. No implementation exists for this story.

Notation in the feature file: `(none)` in an Examples column means "no error code / no warnings in the response"; `(missing)` means the field is left out of the body; `(random id)` is a fresh UUID that matches no row.

## Findings in the requirements

| # | Finding | Where | Effect on the tests |
| --- | --- | --- | --- |
| F-01 | **AC5 says 404 for placing or changing another organization's hub, but the authorization matrix gives every client role 403 on those routes.** Under XD-14 the role check runs first, so a client user of B can never get the 404 over HTTP. The only caller who can place or change hubs (FLEET_MANAGER) sees every organization. | `spec.md:105` vs `contracts/hubs-rest-api.md:11-15`; XD-14 | The AC5 scenario for change/placement asserts 403 with a body that does not depend on whether the id exists. The 404 is proven at contract level under scope B (I-3). QA/PO should align the AC5 wording. |
| F-02 | **Stale XD-12 status.** FR-014 and the capacity contract still say retirement deallocation is "Pending PO approval", but the PO decided it on 2026-12-09 (spec.md:39). | `spec.md:160`, `contracts/capacity-check.md:15` | None for WW-105 (no retirement operation here); a RETIRED vehicle still allocated counts in F, which the tests check. Text fix only. |
| F-03 | **Ambiguous list filter for client roles**: "parameter ignored unless it matches their organization, then empty list". It cannot be read as one rule: does a client user filtering by another organization get its own list or an empty list? | `contracts/hubs-rest-api.md:24` | The tests assert only the safe oracle: no hub of A appears and every listed hub is B's. The exact response needs a decision. |
| F-04 | **XD-04 option B needs a batch registration that the REST contract does not offer.** Option B (recommended) says "register several hubs in one atomic request", but `POST /api/v1/hubs` takes one hub. | `contracts/capacity-check.md:142` vs `contracts/hubs-rest-api.md:21-27` | If the PO picks B, either a batch endpoint is added (new scenarios needed) or B is reachable only through the seed. The `@pending_po` scenario keeps literal BR23. |
| F-05 | **No precedence between refusal codes.** A capacity change can be below occupancy *and* below the fleet (or below the rule *and* below the fleet). The contract lists the checks but not which code wins. | `contracts/capacity-check.md:54`, `contracts/hubs-rest-api.md:26` | The scenarios avoid combined failures. A scenario for the combination needs a decided order (WW-13 decided its own: BR23 first). |
| F-06 | **"Up to 6 decimals" for coordinates does not say what happens with 7.** Refuse with 422, or round (as `numeric(8,6)` would do silently)? | `contracts/hubs-rest-api.md:51-52`, `data-model.md:15-16` | Only the ±90 / ±180 boundaries at 6 decimals are tested. |
| F-07 | **Whether `version` is required on a capacity change is not stated.** The body has it and 409 `VERSION_CONFLICT` exists, but a missing version is not listed. | `contracts/hubs-rest-api.md:26,55` | The AC4 outline assumes 422 `fields.version`, as in the WW-25 vehicle edit (AC8). Confirm with the developer. |
| F-08 | **The AC3 allocation example cannot be tested in WW-105 over the API.** "A 61st vehicle allocated against 60 places" is WW-13's operation. | `spec.md:89` | Covered at contract level (C-9, `admitAllocation` locks the organization) and end-to-end by WW-13. |

## Open questions for the PO / QA

1. AC5 wording vs the role matrix (F-01): keep 403 for client roles on writes, and reword AC5 to "not found for reads, refused without revealing anything for writes"?
2. XD-04 (pending): if option B, is a batch registration endpoint in scope (F-04)?
3. AC4 unknown organization: 422 (Jira text) or 404 (XD-14)? Already listed in WW-153; the `@pending_po` scenario follows the Jira text.
4. Refusal precedence (F-05) and 7-decimal coordinates (F-06): developer decisions, but the tests need them as oracles.

## What cannot be tested until a dependency lands

| Dependency | What waits |
| --- | --- |
| WW-13 (allocation) | Allocating through the product; until then the 60 allocated vehicles are written as fixtures. End-to-end AC3 allocation refusal is WW-13's. |
| WW-23 (rule capacity endpoint) | Rule capacity through HTTP; until then it is written by fixture, and C-8 runs at contract level. |
| WW-33 (relocation marker) | The placement guard on `relocating_to_hub_id` (FR-010) and its test, added by WW-33. |
| WW-87 / WW-88 | Trip start clearing the hub, returns under BR11, return racing a capacity decrease. |
| WW-91 | Retirement confirmation lowering F and occupancy (XD-12). |
| `@axe-core/playwright` in `app/e2e` | The hub page axe check (FR-020, SC-006); adding the dependency is the team's call. |
| Seed profile (FR-019) | Verified by `SyntheticDatasetTest` / `SyntheticDataLoaderIT` (4 hubs, BR11, BR23 without warning), not by Cucumber: no Jira AC. |

A per-organization margin A other than 0.75 has no write path; exact-arithmetic tests with another A (for example 0.80, C = 75, F = 60 → exactly 60, no warning) are unit tests of the pure rule or use a fixture value.

# Review of the 15 stories, the 16 Xray Tests and WW-20

Reviewed 2026-11-19 against live Jira (project `WW`) and `doc/content/requirements/user-stories/`. **Specification** (what should be tested) is kept apart from **execution** (what was run): execution is *none* for all 16 Tests.

## 1. Story and Test reconciliation

"Repo AC" counts numbered *Given* criteria in `usNN.md`; "Jira AC" counts them in the Jira description; "Scenarios" counts Gherkin lines in the linked Test.

| Story | Jira | Test | Repo AC | Jira AC | Scenarios | Points / sprint | Finding |
|-----|------|---------|-----|-----|-------|--------|-----------------------------|
| US01 | WW-13 | WW-36, WW-15 | 7 | 7 | 4 + 1 | none | Overview (AC4) and first-admin provisioning (AC3) only implicit |
| US02 | WW-22 | WW-37 | 7 | 7 | 4 | none | Department transfer with active bookings (AC7) uncovered |
| US03 | WW-23 | WW-38 | 7 | 7 | 5 | none | Adjoining-interval rule (AC5) uncovered |
| US04 | WW-24 | WW-39 | 7 | 7 | 4 | none | Zero-usage display (AC5) uncovered |
| US05 | WW-25 | WW-40 | 7 | 7 | 4 | 8 / I2 | See §2 |
| US06 | WW-26 | WW-41 | 7 | 5 | 5 | none | Jira has 5 ACs, repo 7 with different wording |
| US07 | WW-27 | WW-42 | 7 | 5 | 4 | none | Absent GPS must not read 0,0: no scenario |
| US08 | WW-28 | WW-43 | 7 | 5 | 4 | none | Disabling a vehicle with future reservations: no scenario |
| US09 | WW-29 | WW-44 | 7 | 6 | 5 | none | Counts differ |
| US10 | WW-30 | WW-45 | 7 | 7 | 6 | none | Different criteria numbering |
| US11 | WW-31 | WW-46 | 7 | 6 | 6 | none | Counts differ |
| US12 | WW-32 | WW-47 | 7 | 5 | 5 | none | Counts differ |
| US13 | WW-33 | WW-48 | 7 | 6 | 6 | none | Counts differ |
| US14 | WW-34 | WW-49 | 7 | 6 | 6 | none | Counts differ |
| US15 | WW-35 | WW-50 | 7 | 6 | 6 | none | Counts differ |

Findings valid for all 15:

1. **Independence.** Criteria are mostly black-box and independent of the implementation (no table or class names), which is good. US01–US05 criteria include concurrency and tenancy, which are testable only with persistence (ADR 0002, ADR 0003).
2. **Given/When/Then** is present everywhere. Several *Then* clauses are not measurable yet: "clear reason", "highlighted", "clearly marked". Gherkin must fix a status code, message code or field.
3. **Drift.** US06–US15 in Jira have fewer criteria than the repository and different wording; Jira links to the closed PR branch as "canonical specification". One source of truth is needed ([G-06](gap-register.md)). Only criterion-level mapping of US05 has been done; the other 14 are reconciled at count level and need the same review.
4. **Tests are collections.** One Test issue holds 4–6 scenarios (Xray expects one independently executable scenario). WW-40 was split for WW-25 into atomic Tests WW-60…WW-66 (created 2026-11-19, linked to WW-25 with the `Test` link, all *not executed*); the other 15 Test issues are still collections ([G-07](gap-register.md)).
5. **Business rule IDs** (BR) are not yet used in Gherkin tags as the Product Specification template requires.

## 2. WW-25 (US05) at criterion level

Repository (`us05.md`) and Jira disagree on criteria 5–7:

| # | Repository | Jira |
|--|---------------------------------|---------------------------------|
| 1–4 | Create available; duplicate rejected; edit visible; listed once | same |
| 5 | Missing or invalid attributes: validation, no partial update | Identifier globally unique; organization assignment independent of lifecycle state |
| 6 | Booked or out-of-service vehicle: edit keeps reservation and restrictions | Invalid type or attributes: field-level validation, no partial change |
| 7 | Other organizations' data not exposed | Edit cannot erase reservation, faults or lifecycle state |

Coverage of the repository's 7 criteria plus Jira-only items by Xray Test WW-40:

| Criterion | WW-40 scenario | Atomic Xray Test and Cucumber scenario (PR WW-56) |
|---|---|---|
| Create available (AC1) | 1 | WW-60 `@AC1` |
| Duplicate identifier (AC2) | 2 | WW-61 `@AC2` |
| Edit visible (AC3) | none | WW-62 `@AC3` |
| Listed exactly once (AC4) | none | WW-63 `@AC4` |
| Validation, no partial change (repo AC5 / Jira AC6) | 3 | WW-64 `@AC5` |
| Metadata edit keeps lifecycle (repo AC6 / Jira AC7) | 4 | WW-65 `@AC6` (blocked) |
| Tenant isolation (repo AC7) | none | WW-66 `@AC7` (blocked) |
| Global uniqueness vs organization assignment (Jira AC5) | none | not written: organization model undefined |

Open product decisions (Product Owner): vehicle `type` values, required attributes, and what "organization assignment independent from lifecycle" means for the API. Decided on 2026-11-25: new vehicles start **inactive** until activated ([ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md)), which changes US05 AC1.

## 3. WW-20 review (Create User Stories)

| Item | State on 2026-11-19 |
|---|---|
| Jira | In Review, assignee Nuno Carvalho Costa, due 2026-11-17, labels `carryover-i1`, `tqs-i2` |
| Pull requests | PR [#4](https://github.com/Amorim3000/work-wheels/pull/4) closed unmerged; PR [#21](https://github.com/Amorim3000/work-wheels/pull/21) closed after consolidation; Jira development panel reports 2 declined PRs |
| Content on `main` | 15 stories, personas and epics merged through PR [#22](https://github.com/Amorim3000/work-wheels/pull/22) and [#23](https://github.com/Amorim3000/work-wheels/pull/23) |
| Jira | 15 Stories under 4 Epics; 16 Test issues linked |

**Done since I1:** 15 stories exist in Jira and the repository with Given/When/Then; each is linked to at least one Xray Test; strengthening commits added validation, tenancy and concurrency criteria; the original author's contribution is credited.
**Not done:** story points (14 of 15), sprint assignment (14 of 15), Jira/repository reconciliation, atomic Tests, any execution, and a recorded Product Owner acceptance.
**Recommendation (decision for the team, no transition was made):** keep WW-20 *In Review* until points, sprint assignment and criteria reconciliation are recorded, as the I2 goal requires proof before closing carryovers.

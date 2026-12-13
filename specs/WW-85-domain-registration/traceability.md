> Status: Draft / Pending independent approval; approver: none. Test status vocabulary: designed only (nothing implemented, executed, approved or imported to Xray). The only existing Xray key is WW-92; the others are not invented. Scenario ids are those of [test-design/oracle-matrix.md](test-design/oracle-matrix.md).

# Traceability: WW-85

Only one Test exists in Jira: **WW-92** "AT-US16 — Sign-in, role areas and tenant refusal" (umbrella, labels split-per-ac, domain-iam, no steps, not executed). The test design recommends splitting it into ten atomic tags (AC1a, AC1b, AC2a, AC2b, AC3a, AC3b, AC3c, AC4, AC5, AC6); QA may keep six (one per criterion) and merge the tags (W85-Q15). The split is done by QA or the story author in Jira, never by an agent. New keys do not exist yet and are written `TBD-new (split of WW-92)`.

| Requirement | AC | Spec scenarios | Oracle-matrix ids | Xray Test | Level | Existing tests (by name, to be read before relying on them) | Real gap |
| --- | --- | --- | --- | --- | --- | --- | --- |
| FR-M1, ADR 0014, UC11 (FR-001, FR-005, FR-008 to FR-010) | AC1 | US1.1, US1.4 | A1 to A10 | TBD-new (split of WW-92) AC1a, invitation | API, IT, E2E | `invitations.spec.ts`, `ProvisioningIT`, `ProvisionedJwtConverterTest` | Boundary of 72 h; another organization's pending invitation (A10, W85-Q16) |
| FR-M1, UC11, N5 (FR-002 to FR-004, FR-006, FR-007, FR-011; all Proposed) | AC1 | US1.2, US1.3 | A11 to A26 | TBD-new (split of WW-92) AC1b, domain | API, IT, E2E, property | none (route absent) | Whole domain path; every scenario `@pending_po` |
| FR-M1, §5.2, ADR 0014 (FR-012) | AC2 | US2.1, US2.2 | B1 to B7 | TBD-new (split of WW-92) AC2a, browser | E2E, IT | `login.spec.ts`, `bff.spec.ts`, `BrowserSessionTest`, `recovery.spec.ts` | Role home list is not in Jira; landing page of a two-role person (W85-Q18) |
| FR-M1, §5.2 (FR-013) | AC2 | US2.3 | B8 to B11 | TBD-new (split of WW-92) AC2b, machine | API, IT | `BrowserSessionTest`, `bff.spec.ts` | None found |
| FR-M2, ADR 0016 (FR-016) | AC3 | US3.1 | C1 to C4, C13 | TBD-new (split of WW-92) AC3a, 401 | API | `SecurityApiTest`, `BrowserSessionTest`, `authorization.spec.ts` | Whole-table test; Problem Details shape check (C13) |
| FR-M2, §5.2, ADR 0014 (FR-016, FR-018) | AC3 | US3.2, US3.4 | C5 to C9, C14, E10 to E17 | TBD-new (split of WW-92) AC3b, 403 | API, IT | `SecurityApiTest`, `VehicleApiIT`, `authorization.spec.ts` | Role x route x method on both chains; route-coverage test (C14) |
| FR-M2, §5.2, ADR 0016 (FR-016) | AC3 | US3.3 | C10 to C12, C15 | TBD-new (split of WW-92) AC3c, CSRF | API | `BrowserSessionTest`, `bff.spec.ts` | Every mutating route; registration exemption (C15, the oracle says 202/404, this spec says 202 or 401/403 with the switch off: oracle needs re-approval) |
| BR17, §5.2, XD-14, XD-16 (FR-017) | AC4 | US4.1 to US4.3 | D1 to D13 | TBD-new (split of WW-92) AC4 | API, IT (non-BYPASSRLS), DB | `VehicleApiIT`, `TenantIsolationIT`, `ProvisioningIT`; stack `OrganizationTenantIsolationIT` | Equal answer for foreign and unknown organization id on `/invitations`; 409 leaks (W85-Q11, W85-Q16); identity tables wait for V16 |
| Jira WW-85 AC5, D-10 (PR #80), WW-86 FR-011 (FR-014) | AC5 | US5.1 to US5.3 | E1 to E9 | TBD-new (split of WW-92) AC5 | API, E2E | `login.spec.ts` "a deactivated account cannot sign in" **does not prove AC5** (the user is disabled in the identity provider, E4); stack `AccountAdminApiIT` proves authority only | End state at sign-in with the application's own deactivated state (W85-Q9) |
| §5.2, Jira WW-85 AC6 (FR-015) | AC6 | US6.1, US6.2 | B12 to B18 | TBD-new (split of WW-92) AC6 | E2E, IT | `session.spec.ts` "when the backend session ends" **does not prove expiry** (it clears the cookie, B12); stack `aBrowserSessionOlderThanItsMaximumAgeMustSignInAgain` | Idle value from configuration; absolute age (W85-Q10) |

Mapping of existing Playwright specs to the new keys (to apply when the keys exist): `login.spec.ts` AC2a (and AC5 only for the identity-provider-disabled case); `invitations.spec.ts` AC1a and AC3b; `recovery.spec.ts` AC2a; `session.spec.ts` AC2a and AC6 (see above); `authorization.spec.ts` AC3b and AC4; `bff.spec.ts` AC2a, AC2b and AC3c.

Tags planned: `@REQ_WW-85` on every scenario; `@TEST_<new key>` once keys exist; `@AC1` to `@AC6`. Cucumber location by convention: `app/backend/src/test/resources/features/iam/` (new folder, to confirm with QA).

Requirement checks: FR-M1, FR-M2, BR17 exist in `doc/content/requirements/product-baseline.md`. UC11, N5 and US16 exist only in the Product Specification (live Google Doc), not in the generated baseline.

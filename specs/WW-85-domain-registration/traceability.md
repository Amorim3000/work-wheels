> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Traceability: WW-85

Only one Test exists in Jira: **WW-92** "AT-US16 — Sign-in, role areas and tenant refusal" (umbrella, not executed). It has to be split into **nine** atomic Tests. QA does that in Jira, never an agent; until then each executable scenario carries `@TEST_pending` and the part tag below, and the design files keep `@TEST_TBD-new-split-of-WW-92-<part>`. AC1b (registration by domain) is out of the MVP (PO, 2026-12-14), so it needs no Test.

No Xray execution exists for this story. The tests below ran locally; results are in [handoff.md](handoff.md).

## The nine parts

Backend tests are under `app/backend/src/test/java/pt/ua/workwheels/`, Playwright under `app/e2e/tests/`. "Feature" is `features/iam/registration-sign-in-and-access.feature`.

| Part (key pending) | AC | Requirements | Oracle rows | Feature scenarios | Other automated tests |
| --- | --- | --- | --- | --- | --- |
| **AC1a** registration by invitation | AC1 | FR-M1, ADR 0014, UC11; FR-001, FR-005, FR-008 to FR-010 | A1 to A10 | `@AC1a` (4) | `ProvisioningIT`, `ProvisionedJwtConverterTest`, `SignInAndSessionIT` (8 concurrent first requests); `invitations.spec.ts` |
| **AC2a** browser sign-in, role home, tokens on the server | AC2 | FR-M1, §5.2, ADR 0014; FR-012 | B1 to B7 | `@AC2a` (2) | `SignInAndSessionIT`, `BrowserSessionTest`; `login.spec.ts`, `bff.spec.ts`, `session.spec.ts`, `recovery.spec.ts` |
| **AC2b** machine clients | AC2 | FR-M1, §5.2; FR-013 | B8 to B11 | `@AC2b` (3) | `SignInAndSessionIT`, `JwtValidationTest`, `AccessTokenValidatorTest`; `bff.spec.ts` |
| **AC3a** no credential: 401 | AC3 | FR-M2, ADR 0016; FR-016 | C1 to C4, C13 | `@AC3a` (1) | `AccessMatrixIT`, `SecurityApiTest`; `authorization.spec.ts` |
| **AC3b** insufficient role: 403 | AC3 | FR-M2, §5.2, ADR 0014; FR-016, FR-018 | C5 to C9, C14, E10 to E17 | `@AC3b` (1) | `AccessMatrixIT`, `RouteCoverageIT`, `SecurityApiTest`, `AccountAdminApiIT`; `authorization.spec.ts`, `invitations.spec.ts` |
| **AC3c** CSRF | AC3 | FR-M2, §5.2, ADR 0016; FR-016 | C10 to C12 | `@AC3c` (2) | `AccessMatrixIT`, `BrowserSessionTest`; `bff.spec.ts` |
| **AC4** isolation between organizations | AC4 | BR17, §5.2, XD-14, XD-16; FR-017 | D1 to D12 | `@AC4` (2) | `ExistenceHidingIT`, `TenantIsolationIT`, `OrganizationTenantIsolationIT`, `TenantContextFilterTest`, `VehicleApiIT`; `authorization.spec.ts` |
| **AC5** deactivated account cannot sign in | AC5 | Jira AC5, D-10, WW-86 FR-011; FR-014 | E1 to E9 | `@AC5` (3) | `SignInAndSessionIT`, `AccountStatusIT`, `AccountAdminApiIT`, `App.test.ts`; `deactivated-sign-in.spec.ts`; `login.spec.ts` (user disabled in the identity provider) |
| **AC6** the session ends | AC6 | §5.2, Jira AC6; FR-015 | B12 to B18 | `@AC6` (3) | `SignInAndSessionIT` (configured 30 min and 8 h), `AccountAdminApiIT`; `session-expiry.spec.ts` (real time, shortened limits), `session.spec.ts` (sign-out; the cookie-removal test there does **not** prove expiry) |

Rows A11 to A26, C15 and D13 describe domain registration and are out of scope.

## Design scenarios without a literal executable copy

| Design scenario | Where it is checked, or why not |
| --- | --- |
| Invitation valid for 72 hours, boundary to the second (AC1a) | `ProvisioningIT` checks an invitation that expired 5 s ago and `InvitationService` uses 72 h from the clock; the two instants around 72 h are not simulated end to end, because Authentik holds its own expiry |
| Extra field `"roles"` in an invitation is 400 (AC1a) | The field is ignored, not refused, and grants nothing: `ProvisioningControllerTest.extraFieldsInTheBodyNeverChangeTheInvitation`. Divergence recorded in [decisions.md](decisions.md#regression-references-w85-q18) |
| Wrong password, unknown person, empty form (AC2a) | `login.spec.ts` |
| Silent sign-in, then password once the identity provider's session ended (AC6) | `session-expiry.spec.ts` |
| Reactivated person signs in again (AC5) | `SignInAndSessionIT`, by changing the row: no product operation reactivates an account |
| A deactivated and an unknown person get the same public answers (AC5) | `recovery.spec.ts`, `login.spec.ts` (unknown person); not compared for a deactivated person |
| A role added to an open session applies on the next request (AC3b) | Depends on the ADR 0014 amendment; `LocalRoleAuthorityIT` covers it under the switch, `AccountAdminApiIT` pins the rule in force |
| `PUT` on a foreign vehicle by a client manager is 404 (AC4) | 403 for both ids: the route is the fleet manager's ([decisions.md](decisions.md#regression-references-w85-q18)) |

Requirement checks: FR-M1, FR-M2, BR17 exist in `doc/content/requirements/product-baseline.md`. UC11, N5 and US16 exist only in the Product Specification (live Google Doc), not in the generated baseline.

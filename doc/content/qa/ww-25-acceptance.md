# WW-25 acceptance tests: contract, status and Xray plan

Jira [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) (US05, register and edit fleet vehicles), QA task [WW-56](https://work-wheels-tqs.atlassian.net/browse/WW-56). Specification: [us05.md](../requirements/user-stories/us05.md).

!!! warning "Status on 2026-11-19: not passing"
    WW-25 is **not implemented**. The Cucumber scenarios are written and runnable, but they fail (HTTP 404) or are pending. They are tagged `@wip` and excluded from the default build, so the build stays green without any scenario being reported as passed. Nothing was mocked to hide this.

## 1. API contract proposed by QA (unconfirmed)

No implementation agent confirmed this contract: the session that answered owns documentation only, and the WW-25 assignee's agent was not reachable. The Product Owner or the implementer must confirm or correct it before the scenarios are treated as the specification.

| Operation | Request | Success | Failure |
|---|---|---|---|
| Register | `POST /api/v1/vehicles` `{identifier, type, attributes{}}`, role fleet manager | `201` + `{id, identifier, type, attributes, state: "AVAILABLE"}` | `409 {code: "VEHICLE_IDENTIFIER_TAKEN"}`; `422 {code: "VALIDATION_FAILED", fields: [{field, message}]}` |
| Edit | `PUT /api/v1/vehicles/{id}` type and attributes only | `200`, state and identifier unchanged | `422` as above |
| List | `GET /api/v1/vehicles` | `200`, array, each identifier once | `401 {code: "UNAUTHENTICATED"}`, `403 {code: "ACCESS_DENIED"}` |

Error bodies reuse the existing `{code}` shape of the security layer in the unpushed OIDC work. **Open decisions (Product Owner):** values of `type` (`ELECTRIC_BIKE` and `CARGO_BIKE` are placeholders from the README), required attributes, whether a new vehicle starts as available (the US05 text) or inactive, and what "organization assignment independent of lifecycle" means for the API.

## 2. Scenarios

File: `app/backend/src/test/resources/features/fleet/vehicle-registration.feature`. Each scenario carries `@TEST_<key>` of an atomic Xray Test, created from the 4-scenario collection WW-40 (which stays as the parent specification) and linked to WW-25 with the `Test` link.

| Criterion | Xray Test | Scenario | Result on 2026-11-19 (real run) |
|---|---|---|---|
| AC1 create as available | WW-60 | 1 | **fail** `expected 201 but was 404` |
| AC2 duplicate rejected | WW-61 | 1 | **fail** precondition `201` was `404` |
| AC3 edit visible | WW-62 | 1 | **fail** precondition `201` was `404` |
| AC4 listed once | WW-63 | 1 | **fail** precondition `201` was `404` |
| AC5 invalid, no partial change | WW-64 | outline, 2 examples | **fail** `expected 422 but was 404` (both) |
| AC6 reserved vehicle keeps state | WW-65 | 1 | **error, pending**: no way to set `RESERVED` (needs US10 or fault flow) |
| AC7 tenant isolation | WW-66 | 1 | **fail** precondition `201` was `404` (also needs roles and an organization model) |

Jira-only criterion (global uniqueness vs organization assignment) has no scenario because the organization model is undefined.

Result: `Tests run: 8, Failures: 7, Errors: 1, Skipped: 0` for `mvn verify -Dcucumber.filter.tags="@REQ_WW-25"`. The default build reports the same 8 scenarios as **skipped** (`@wip`).

Run them yourself:

```bash
cd app/backend
mvn -B verify                                  # default: 8 skipped, build green
mvn -B verify -Dcucumber.filter.tags="@REQ_WW-25"   # real run: expected to fail until WW-25 lands
```

## 3. Hand-off for the implementer

1. Implement against the contract (or change the contract and the steps together).
2. Replace `ApiClient.signInAs` (it sends no token: gap G-05) with a real token for the role.
3. Implement the blocked givens (`RESERVED` state, other organization) when booking and tenancy exist.
4. Remove `@wip` from the feature; CI then gates the scenarios.

Steps never contain assertions that can pass without the endpoint: every `Then` reads the HTTP response of the running application.

## 4. Xray import

Workflow `.github/workflows/xray-import.yml` (manual) downloads the CI artifact `cucumber-reports`, refuses to continue when a scenario lacks a `@TEST_<key>` tag (an unmapped scenario could create new Tests), and posts `cucumber.json` to `POST /api/v2/import/execution/cucumber` after authenticating. It replaces the JUnit importer, which creates Tests for unmapped test cases. Tag form `@TEST_<key>` follows the sample Cucumber JSON of the [Xray Cloud REST v2 documentation](https://docs.getxray.app/display/XRAYCLOUD/Import+Execution+Results+-+REST+v2); the exact matching rules are not stated there and **must be confirmed by the first real import**.

**Executed imports: none.** Blocker: no Xray Cloud API key is stored as `XRAY_CLIENT_ID` / `XRAY_CLIENT_SECRET` (repository secrets list is empty; the Atlassian MCP has no tool to create an Xray key; the GitHub account is not an admin). A Jira API token is not an Xray key. Admin steps are in the gap register G-01 in the quality manual PR (WW-55). Until a Test Execution exists, no result is recorded in Xray.

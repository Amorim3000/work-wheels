# WW-25 acceptance tests: contract, status and Xray plan

Jira [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) (US05, register and edit fleet vehicles), QA task [WW-56](https://work-wheels-tqs.atlassian.net/browse/WW-56). Specification: [us05.md](../requirements/user-stories/us05.md).

!!! info "Status on 2026-12-01: backend on `main` (PR #43 and #67), screens on branch `WW-25-register-and-edit-vehicles`, not Done"
    The backend was merged with PR #43 (2026-11-27, without a recorded approval) and its review fixes with PR #67. The screens for Fleet Managers and Client Managers and their tests are on branch `WW-25-register-and-edit-vehicles` (section 5), in review in pull request #79. Sections 1 to 4 describe the backend as of 2026-11-27; section 5 describes the screens. All 13 Cucumber scenarios (8 Xray Tests: WW-60 to WW-66 and WW-101) run in `mvn verify` against the real application, real PostgreSQL 18 (Testcontainers), the real Flyway migrations and signed test tokens, and pass locally. Every scenario carries an `@TEST_<key>`. The technical contract values (H1 to H15) were approved by the Product Owner on 2026-11-27 ([vehicle contract](../requirements/vehicle-contract.md)). **WW-25 is not Done**: it needs human review and approval of the screens, and the Jira AC1 / Xray WW-60 alignment (section 4). The Xray execution WW-132 of the merged backend was checked by a person (all 8 Tests passed).

## 1. API contract

The contract was first proposed by QA and is now implemented; every value that is not fixed by an approved acceptance criterion is a hypothesis listed with rationale, examples and the open N8 conflict (explicit activation versus "created available") in [vehicle contract hypotheses](../requirements/vehicle-contract.md).

## 2. Scenarios

File: `app/backend/src/test/resources/features/fleet/vehicle-registration.feature`. Each scenario carries `@TEST_<key>` of an atomic Xray Test, created from the collection WW-40 (legacy parent) and linked to WW-25 with the `Test` link. The meaning of each criterion is defined once in [US05](../requirements/user-stories/us05.md) (closeout alignment table); the Jira and Markdown numbering differ, the logical criterion is the reference.

| Logical criterion | Xray Test | Scenarios | Notes |
|---|---|---|---|
| Registration (AC1) | WW-60 | 1 | `AVAILABLE`, inactive and unallocated asserted (the former untagged "inactive" scenario was merged here) |
| Uniqueness (AC2) | WW-61 | outline of 2 examples (exact, case variant) + 1 whitespace variant | original unchanged; concurrent duplicates covered by `VehicleApiIT` (12 threads: one `201`, eleven `409`) |
| Edit (AC3) | WW-62 | 1 | state, activation and allocation asserted unchanged |
| List (AC4) | WW-63 | 1 | listed exactly once |
| Validation | WW-64 | outline of 3 examples (invalid type, blank identifier, missing `model`) | no partial change |
| Reservation and safety | WW-65 | 1 | `RESERVED` set by writing the row through the repository (fixture): **no integrated booking coverage** |
| Tenant isolation | WW-66 | 1 | positive controls included; role and 404 rules in `VehicleApiIT` |
| Concurrent edit | WW-101 (new) | 2 (missing version `422`, stale version `409`) | the two formerly untagged scenarios; Test created 2026-11-27 and linked to WW-25 |

WW-65 keeps the type `ELECTRIC_BIKE`: changing the type of a non-`AVAILABLE` vehicle is rejected (`VEHICLE_TYPE_LOCKED`), covered in `VehicleApiIT`. WW-66 allocates the vehicle to a second synthetic organization (test-only membership) and adds the positive controls. A QA owner should confirm that WW-65, WW-66 and WW-101 still match the Xray Test descriptions.

Local result of `./mvnw -B verify` on 2026-11-27 (this head, before CI): 164 unit tests and 97 integration tests (including `AcceptanceIT`, 13 scenarios), 0 failures. New since the previous status: `TelemetryMqttDeliveryIT`, `FlywayUpgradeIT` and extended `OpenApiIT`. Pending and undefined steps are reported as errors by this setup, never as passed.

Run them yourself:

```bash
cd app/backend
mvn -B verify          # runs unit tests, then the integration and Cucumber suites; needs Docker
```

Beyond Cucumber, `VehicleApiIT` covers concurrent duplicate registration, concurrent edits with the same `version`, role gates, organization isolation (including a client manager with no organization: denied, never global), and every state rule; `VehicleTest` covers the domain rules without Spring; `ArchitectureTest` enforces the module boundaries.

## 3. Remaining hand-off

1. ~~Product Owner decisions on the hypotheses~~ Done: H1 to H15, table T1, V5 (existing vehicles inactive) and activation (WW-91) were decided on 2026-11-27. Remaining outside the repository: update the AC1 text in Jira WW-25 and align the Xray test WW-60 (QA).
2. Test identities are synthetic RS256 tokens validated with the production issuer and audience rules; they prove API authorization, not Authentik.
3. Allocation of a vehicle to an organization (US01) and booking (US10) do not exist; their states are produced by fixtures.

Steps never contain assertions that can pass without the endpoint: every `Then` reads the HTTP response of the running application.

## 4. Xray import

Workflow `.github/workflows/xray-import.yml` (manual, on the default branch) downloads the CI artifact `cucumber-reports`, refuses to continue when a scenario lacks a `@TEST_<key>` tag, and posts `cucumber.json` to `POST /api/v2/import/execution/cucumber` after authenticating with the repository secrets `XRAY_CLIENT_ID` / `XRAY_CLIENT_SECRET` (the reviewer confirmed they exist; their validity and permissions are verified only by a successful import). The WW-67 execution of 2026-11-23 is not evidence for the final commit.

**Import done (2026-11-27).** Workflow run [46000836882](https://github.com/Amorim3000/work-wheels/actions/runs/46000836882) imported the `cucumber-reports` artifact of CI run [45999025621](https://github.com/Amorim3000/work-wheels/actions/runs/45999025621) (branch `WW-25-i2-core-integration`, code commit `c8126709f46291adb42ed5e15282659e5d68aaa6`; 13 scenarios, all tagged, all steps passed in the artifact) and created Test Execution [WW-102](https://work-wheels-tqs.atlassian.net/browse/WW-102), linked to WW-25 with the run and SHA in its description. The per-test statuses inside Xray were **not read back** by the agent (no Xray API access): a person must open WW-102 and confirm them. The workflow was dispatched from the PR branch because the copy on `main` is the older JUnit importer; the branch file was not changed in this closeout. Known limits of the workflow guard: it checks tag syntax, not that the key exists, and does not validate the run's branch or SHA (tracked in WW-76); the 8 keys were checked by hand.

**Import of the merged backend (2026-12-01).** Workflow run [46743776417](https://github.com/Amorim3000/work-wheels/actions/runs/46743776417) imported the `cucumber-reports` artifact of the `main` CI run [46485911516](https://github.com/Amorim3000/work-wheels/actions/runs/46485911516) (commit `c4bff41`, which contains PR #43 and #67) and created Test Execution [WW-132](https://work-wheels-tqs.atlassian.net/browse/WW-132). Its preflight mapped the 13 scenarios to the 8 Tests (WW-60 to WW-66, WW-101), all `PASSED` in the artifact. It was dispatched from branch `WW-25-register-and-edit-vehicles` because the copy on `main` ran the checkout after the download, which emptied the workspace and lost the report (failed run 46743351221, nothing sent to Xray); the branch fixes the step order. The screens on this branch do not change the backend, so this execution covers the backend that the screens call.

**Human check (2026-12-01).** A team member (GitHub `Amorim3000`) opened WW-132 in Jira and confirmed that all 8 Tests (WW-60 to WW-66, WW-101) are `PASSED`.

Done is still pending: the review and merge of the screens (section 5) and the Jira AC1 text and Xray WW-60 alignment. The Product Owner decisions on the hypotheses are taken, and PR #67 was reviewed and merged.

## 5. Screens (web UI)

Branch `WW-25-register-and-edit-vehicles`. The backend API is unchanged; the screens only call it.

| Persona | Where | What |
|---|---|---|
| Fleet Manager | Fleet area, section **Vehicles** (`/app/fleet/vehicles`) | Inventory table (identifier, type, model, state, active, organization); **Register vehicle** opens the form; **Edit** per row, except retired vehicles. The identifier is locked on edit; the type is locked unless the vehicle is `AVAILABLE`; optional details are name and value pairs with name suggestions |
| Fleet Manager | Fleet area, section **Overview** (`/app/fleet`) | Read only: counts and shortcuts to the other sections, no forms. Counts computed from the real inventory and organization list; a source that cannot be read is shown as `Unavailable`, never as 0 (ADR 0013), and so is the organization of an allocated vehicle in the inventory. The `Inactive` count is the activation flag, separate from the state |
| Client Manager | Organization area (`/app/client`) | Read-only inventory of their own organization (no register or edit, no organization column) |

**Fleet area layout.** A side menu named *Fleet sections* holds Overview, Vehicles, Maintenance, Organizations and People, each at its own URL under `/app/fleet`. Each form is in exactly one section: vehicles in Vehicles, the client organization in Organizations, the invitation in People. Maintenance (`/app/fleet/tickets`) is the WW-116 ticket screen, unchanged: merging `main` into this branch replaced its two-tab bar (Overview, Maintenance) with this menu, and kept the URL and the label. Its E2E specs (`tickets.spec.ts`, `technician-tickets.spec.ts`, `ticket-resolution.spec.ts`) were not edited.

**Screen labels (Product Owner decision, 2026-12-07).** The inventory column is `Active` and the overview tile `Inactive`, for both Fleet and Client Managers: they show the activation flag, which is separate from the operational state (ADR 0013). They replace "Offered to clients", which was wrong for an active vehicle in maintenance or reserved (finding F2 of the exploratory session [EXP-I3-WW25-01](https://github.com/Amorim3000/work-wheels/tree/WW-25-register-and-edit-vehicles/qa/exploratory/EXP-I3-WW25-01), raised on PR #79). Offering vehicles to clients depends on activation (WW-91) and booking, which do not exist yet.

The form mirrors the backend formats (identifier, detail names, lengths, at most 20 attributes) for early feedback; the backend stays the authority. Backend error codes are shown as messages, and `VALIDATION_FAILED` lists the invalid fields. A version conflict, a type lock, a retired vehicle or a vanished vehicle closes that vehicle's editor, names the vehicle in the message and reloads the list. While a save is in flight the other **Edit** buttons and the form's **Cancel** are disabled, and the Fleet side menu is held, so the answer (saved, refused or rejected) reaches a form that is still on screen (the primary navigation between areas and the browser's back button are not held); a saved vehicle replaces its row at once, so editing it again before the list reloads sends the new version; a registration that finishes does not close the editor of another vehicle.

Tests:

| Level | File | What it proves |
|---|---|---|
| Component (Vitest, jsdom, stubbed `fetch`) | `app/frontend/src/pages/Vehicles.test.ts`, `Areas.test.ts`, `Sections.test.ts` | Exact request bodies (no identifier on edit, current `version`), the message for each backend error code the screen handles, conflict handling (including a save still in flight), the overview counts and the `Unavailable` organization source, the Fleet sections and that each form is in one section only, the detail limit, locked fields, editor focus, read-only mode, detail suggestions, section routing; the browser format rules (`INPUT_RULES`) against the contract cases in both directions, so the form is not looser than the backend and stricter only on purpose (it refuses surrounding spaces, which the backend trims) |
| End to end (Playwright, real stack, no mocks) | `app/e2e/tests/vehicles.spec.ts` | Only that the pieces work together: register and edit through the UI with persistence after a reload (the edit also proves the `version` round trip); real backend refusals (409 duplicate, 422 with the invalid field) are shown as readable messages; a Client Manager signed in through Authentik sees their organization's vehicle and neither another organization's nor an unallocated one (a deliberate overlap with the backend isolation tests, because it is security; the allocation is a test-only SQL fixture, since no allocation endpoint exists yet). Each test deletes the vehicles it created |

Business rules are not repeated in the UI tests: initial state, case-insensitive uniqueness, version conflicts, the type lock, `422 VALIDATION_FAILED` and the 20-attribute limit are covered by `VehicleTest`, `VehicleApiIT` and the Cucumber scenarios (WW-60 to WW-101).

# WW-25 vehicle contract: hypotheses approved by the Product Owner

Jira [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) (US05, register, edit and list vehicles). Implemented on branch `WW-25-i2-core-integration` ([PR #43](https://github.com/Amorim3000/work-wheels/pull/43), merged into `main` on 2026-11-27 without a recorded approval; its review fixes follow in a separate PR); **not Done** until that follow-up is approved (section 4.2 is decided).

**Provenance (updated 2026-11-27).** The product baseline is the [Product Specification](product-specification.md) and Afonso's accepted decisions in PR #48 (ADRs 0010 to 0017). The human reviewer of PR #43 exercised the application and reported it working, and accepted the flexible attribute approach, the provisional fault-code table and the unknown-fault policy; the exact tested commit and scenarios of that session are not confirmed ([exploratory notes](../qa/exploratory-session-i2.md)). The Product Owner approved H1 to H15, including the numerical validation limits, as stated in the table below (2026-11-27, review of the PR #43 follow-up). Types `ELECTRIC_BIKE` and `CARGO_BIKE` and new vehicles created `AVAILABLE`, inactive and unallocated follow the product specification, ADR 0013 and the reviewer. Changing a hypothesis means changing the domain rule, its unit test and, where visible, the Cucumber scenario.

## 1. What the approved criteria fix, and what they leave open

| Source | Fixed | Left open (hence a hypothesis here) |
|---|---|---|
| US05 AC1 | Unique identifier + type + attributes creates a vehicle in the available state | Allowed types, attribute names, identifier format |
| US05 AC2 | Duplicate identifier rejected, original unchanged | HTTP status and error code |
| US05 AC3 | Editing type or editable attributes shows in the inventory | Which attributes are editable; whether the type may change in every state |
| US05 AC4 | Listed exactly once with identifier and state | Response shape |
| Jira AC5 | Identifier is unique in the global inventory; organization assignment is independent of the lifecycle availability state | Nothing: `organization_id` is a separate nullable column, never read or written by registration or edit |
| QA AC5 / Jira AC6 | Invalid type or missing required attributes fail without partial change | Which attributes are required |
| QA AC6 / Jira AC7 | Metadata edit cannot erase a reservation, active faults or lifecycle state | See sections 4 and 5 |
| QA AC7 | A client manager of an unrelated organization sees no other organization's vehicles | Exact role matrix |

## 2. Specification conflict N8, resolved in code by ADR 0013 (pending confirmation)

The approved US05 AC1 (original text, kept unchanged in [US05](user-stories/us05.md)) says a newly registered vehicle is created **in the available state**. The product specification (N8) and [ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md) (product-owner review, 2026-11-24) add that "active" is a **flag separate from the state** and a new vehicle is created **inactive**. Both are now true in the code: a new vehicle has `state = AVAILABLE` **and** `active = false`; state is independent of `active`, and edits change neither. Activation, deactivation, retirement and the removal confirmation are `POST /api/v1/vehicles/{id}/activate|deactivate|retire|confirm-removal` with `{"version": n}`, fleet manager only (WW-91, [contract](https://github.com/Amorim3000/work-wheels/blob/main/specs/WW-91-vehicle-activation/contracts/vehicle-lifecycle-api.md)). The rule "an inactive vehicle is never offered" needs search and booking and is **pending** (WW-29, WW-30). Existing rows migrate to `active = false` (migration `V5`), because they predate the flag and nothing can activate them yet; their state is untouched. Scenario `@TEST_WW-60` keeps its original wording (state `AVAILABLE`), which still holds; the inactive flag is asserted by a new scenario without Xray tag. **The Product Owner / QA should confirm that this reading of AC1 is intended.**

## 3. Resource and data

Base path `/api/v1/vehicles`. Changed in the 2026-11-26 alignment: the vehicle body gains `active`; `version` is mandatory on `PUT`; identifier uniqueness is case-insensitive. Authentication: the browser uses the backend-for-frontend session cookie (mutations also need the CSRF token from `GET /api/v1/csrf` in `X-XSRF-TOKEN`); machine clients send an OIDC bearer token (no CSRF). Without either: `401 UNAUTHENTICATED`. Authorization is by role and, for client managers, by organization (row-level security, ADR 0016).

| Operation | Role | Success | Notes |
|---|---|---|---|
| `POST /api/v1/vehicles` | fleet manager | `201`, `Location: /api/v1/vehicles/{id}`, vehicle body | Created `AVAILABLE` and `active: false`, `organizationId` null |
| `GET /api/v1/vehicles` | fleet manager (all), client manager (own organization only) | `200`, bare JSON array | Ordered by identifier |
| `GET /api/v1/vehicles/{id}` | same as list | `200`, vehicle body | Outside the caller's scope: `404`, same as a missing id |
| `PUT /api/v1/vehicles/{id}` | fleet manager | `200`, vehicle body | Full replace of type and attributes; `version` mandatory; never changes `state`, `active` or `organizationId` |

Employee and technician receive `403 ACCESS_DENIED` on every call.

Vehicle body:

```json
{
  "id": "6f1d3c1e-8a3e-4a1b-9a53-0d1d5d6d4b11",
  "identifier": "WW-TEST-0001",
  "type": "ELECTRIC_BIKE",
  "state": "AVAILABLE",
  "active": false,
  "attributes": {"model": "Test-E1", "colour": "green"},
  "organizationId": null,
  "version": 0
}
```

Register request (`state`, `active` and `organizationId` are not accepted from the client and are ignored if sent):

```json
{"identifier": "WW-TEST-0001", "type": "ELECTRIC_BIKE", "attributes": {"model": "Test-E1", "colour": "green"}}
```

Edit request (`identifier` is optional and, if present, must equal the stored one ignoring case and surrounding spaces; `version` is **required**: absent is `422` on field `version`):

```json
{"identifier": "WW-TEST-0001", "type": "ELECTRIC_BIKE", "attributes": {"model": "Test-E2"}, "version": 0}
```

## 4. Hypotheses (APPROVED by the Product Owner, 2026-11-27)

H1 to H15 are **APPROVED** by the Product Owner as written below (2026-11-27). **Changed in the 2026-11-26 alignment: H3, H6, H7 (detail), H13.** The previous wording is recorded in section 4.1.

| # | Hypothesis | Rationale | Alternative |
|---|---|---|---|
| H1 | Types: `ELECTRIC_BIKE`, `CARGO_BIKE` | README placeholders; no PO list exists | Other or more types; type as reference data instead of an enum |
| H2 | States: `AVAILABLE`, `RESERVED`, `IN_USE`, `MAINTENANCE`, `RETIRED` | Lifecycle of the product specification | Different names, for example `OUT_OF_SERVICE` instead of `MAINTENANCE` |
| H3 (changed) | New vehicle starts with `state = AVAILABLE` and `active = false`; `active` is a flag independent of state, changed only by the WW-91 operations | Approved US05 AC1 (available) plus ADR 0013 (inactive until activated); see section 2 | New state `INACTIVE` instead of a flag (rejected by ADR 0013) |
| H4 | Required attribute: `model`, non-blank, at most 80 characters | AC5 needs at least one required attribute to be testable | Other required set (serial number, battery capacity) |
| H5 | Extra attributes allowed: string to string, at most 20 entries, key `[a-z][a-z0-9_]{0,31}`, value at most 120 characters | Keeps the inventory extensible without a schema change | Typed attributes per vehicle type |
| H6 (changed) | Identifier: 3 to 64 characters after trimming, `^[A-Za-z0-9][A-Za-z0-9._-]*$`, globally unique **ignoring case** (`WW-1` and `ww-1` are the same vehicle); stored as entered; telemetry lookup uses the same case-insensitive form | Telemetry uses it as `vehicle_id` (MQTT topic safe: no `/`, `+`, `#`, spaces); two identifiers differing only by case are ambiguous on the wire and an operator mistake. Enforced by a unique index on `lower(identifier)`, the only authority | Case-sensitive (previous H6) |
| H7 | Identifier is immutable; a value in the PUT body that differs (ignoring case and surrounding spaces) is `422` on field `identifier` | Telemetry and history refer to it | Allow rename with history |
| H8 | Type may change only while `AVAILABLE`; any other non-retired state returns `409 VEHICLE_TYPE_LOCKED` | A reserved or in-use vehicle of another type would break the booking made for it | Allow type change in every state |
| H9 | Attribute edits are allowed in every state except `RETIRED` (`409 VEHICLE_NOT_EDITABLE`) | Metadata edit must not affect reservation (AC7) | Forbid edits while `RESERVED` or `IN_USE` |
| H10 | Edits never change state or organization; there is no state endpoint in WW-25 | Jira AC7. State changes belong to booking, maintenance and the internal `FleetApi.markUnderMaintenance` | Add `PATCH /state` later |
| H11 | Vehicles are created unallocated; allocation to an organization belongs to US01 and has no endpoint here | Allocation is independent of state (Jira AC5) | Fleet manager allocates at registration |
| H12 | Authorization: create and edit only fleet manager; list and get fleet manager (all) and client manager (own organization); employee and technician none | Matches the four personas; client managers need an inventory view for AC7 | Employees may list the available vehicles of their organization (likely needed by US10) |
| H13 (changed) | Optimistic locking: every vehicle has a `version`; `PUT` **must** carry it in the body (absent: `422` on field `version`); a stale value is `409 VEHICLE_VERSION_CONFLICT`; two parallel `PUT`s with the same version: one `200`, one `409` | Two fleet managers editing at once must not silently overwrite each other | HTTP `If-Match` instead of the body field (out of scope); optional version (previous H13) |
| H14 | A vehicle outside the caller's organization is reported as `404`, never `403` | No existence leak (AC7) | `403` |
| H15 | Validation runs before state rules: an invalid edit of a retired vehicle is `422`, a valid one is `409` | Field errors do not depend on state | State first |

### 4.1 What changed (before and after)

| # | Before | After |
|---|---|---|
| H3 | New vehicle `AVAILABLE`, no active flag, conflict N8 open | `AVAILABLE` and `active=false`; activation endpoint pending (own story) |
| H6 | Case-sensitive: `WW-1` and `ww-1` were two vehicles | Case-insensitive unique, trimmed; database index on `lower(identifier)` |
| H13 | `version` optional, last write wins without it | `version` mandatory |
| T1 (telemetry, new) | Any fault code moved the vehicle to maintenance | Only blocking or unknown codes do; see the [telemetry contract](../architecture/telemetry-contract.md) |

### 4.2 Product Owner decisions (2026-11-27)

1. **AC1 reading:** a new vehicle is `AVAILABLE` and `active=false` at once (H3, N8, ADR 0013). Decided: activation belongs to WW-91, and the AC1 text changes to say so ([US05](user-stories/us05.md)).
2. **Existing vehicles migrate to inactive** (`V5`): confirmed.
3. **H6:** identifiers unique ignoring case (previously case-sensitive). Approved by the PO (2026-11-27).
4. **H13:** `version` mandatory on `PUT`; clients that omitted it now get `422`. Approved by the PO (2026-11-27).
5. **T1:** the fault-code table (blocking: `E10` brakes, `E20` battery, `E30` motor, `E42` generic safety; cosmetic: `C01`, `C02`; unknown is blocking). Approved by the PO as it stands, including "unknown is blocking" (2026-11-27).
6. All other hypotheses (H1, H2, H4, H5, H7 to H12, H14, H15) are approved by the PO (2026-11-27). The flexible string attributes with a mandatory `model` are kept for this iteration (reviewer, 2026-11-27); typed fields only when a real business rule needs them.

## 5. Errors

Every error is RFC 9457 `application/problem+json` (ADR 0016): `type`, `title`, `status`, `detail`, `instance` plus the stable refusal code as the extension member `code`; validation adds `fields: [{field, message}]`. `401` and `403` come from the security filters with the same shape (`type`, `title`, `status`, `code`).

| Status | Code | When |
|---|---|---|
| 422 | `VALIDATION_FAILED` | Invalid or missing identifier, type or attributes (on register or edit), or a missing `version` (edit, field `version`); all violations are listed |
| 409 | `VEHICLE_IDENTIFIER_TAKEN` | Identifier exists, ignoring case (enforced by the database unique index on `lower(identifier)`, so concurrent requests produce one `201` and the rest `409`) |
| 409 | `VEHICLE_NOT_EDITABLE` | Edit of a `RETIRED` vehicle |
| 409 | `VEHICLE_TYPE_LOCKED` | Type change while not `AVAILABLE` |
| 409 | `VEHICLE_VERSION_CONFLICT` | Stale `version`, or a concurrent edit lost the optimistic lock |
| 404 | `VEHICLE_NOT_FOUND` | Unknown id, malformed id, or outside the caller's organization |
| 400 | `MALFORMED_REQUEST` | Body is not valid JSON of the expected shape (an invalid `type` is still `422`, because `type` is read as text) |
| 401 / 403 | `UNAUTHENTICATED` / `ACCESS_DENIED` | No token / wrong role or client manager without a local membership |

Validation error example (`POST` with `"type": "HOVERBOARD"`, status `422`, `Content-Type: application/problem+json`):

```json
{
  "type": "about:blank",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "Vehicle data is invalid",
  "instance": "/api/v1/vehicles",
  "code": "VALIDATION_FAILED",
  "fields": [{"field": "type", "message": "must be one of [ELECTRIC_BIKE, CARGO_BIKE]"}]
}
```

Duplicate example (`409`):

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "Another vehicle already has this identifier",
  "instance": "/api/v1/vehicles",
  "code": "VEHICLE_IDENTIFIER_TAKEN"
}
```

Field names for attributes are `attributes.<name>` (for example `attributes.model`), or `attributes` for the entry-count limit.

## 6. Module contract for other modules

Only `pt.ua.workwheels.fleet.api` is visible to other modules (enforced by `ArchitectureTest`): `FleetApi.findByIdentifier(String)` (trimmed, case-insensitive, the same form as uniqueness) and the idempotent `markUnderMaintenance(UUID)`, which moves `AVAILABLE`, `RESERVED` and `IN_USE` to `MAINTENANCE` and does nothing for `MAINTENANCE` and `RETIRED`. Calling it with an unknown id throws `VehicleNotFoundException` (a `NoSuchElementException`, so callers can catch it without importing the fleet domain).

## 7. What this is not

- No booking, no allocation, no activation or deactivation endpoint, no fault tickets and no retirement operation exist: states other than `AVAILABLE` are reachable only through `markUnderMaintenance` or, in tests, by writing the row through the repository.
- Two kinds of evidence are kept apart: the API integration tests (`VehicleApiIT`, Cucumber) use synthetic personas signed with a test key and prove the API authorization rules, not Authentik; the Playwright suite (`make e2e`) signs in through the real Authentik stack and the backend-for-frontend, but covers the vehicle API only in part.
- Client manager to organization resolution uses the existing local `MembershipService` (synthetic data).

## 8. Migrations and the fault policy

- **V5** (fleet): adds `active boolean NOT NULL DEFAULT false` (existing rows become inactive, their state untouched) and replaces the case-sensitive unique constraint by a unique index on `lower(identifier)`. If existing rows differ only by case the migration **fails explicitly** and rolls back; no record is merged or renamed silently. Resolve the collision by hand (rename or remove one row) and migrate again.
- **V6** (identity): one membership per `(subject, role)`. **V7** (security): row-level security on `vehicle` and `vehicle_attribute`.
- **V8** (identity): `department.is_default`, at most one per organization, where an invited fleet manager, technician or client manager lands (an employee lands in the department the inviting client manager names, else in that manager's own department). Backfill: Fleet Operations for the operator; for a client, its `General` department, else the first by name (never by id order).
- Evidence: `FlywayUpgradeIT` (clean boot; upgrade from the V4 schema with rows kept and V8 defaults chosen by rule; V5 collision failure with nothing changed).
- **Local development databases** that already applied V6 before V5 existed fail Flyway validation (out-of-order). Recreate them with `make reset`; this destroys the local stack and its volumes, so never run it against a shared database (none existed). A database created before the application role split also needs a reset, because the role script runs only on a fresh volume.
- **Fault policy (ADR 0013; table T1 approved by the Product Owner, 2026-11-27).** Blocking faults move a registered vehicle to maintenance; cosmetic faults do not. Codes: blocking `E10` brakes, `E20` battery, `E30` motor, `E42` general safety; cosmetic `C01`, `C02`. An unknown code is treated as blocking (conservative simulator policy). The table and the unknown-code policy were approved by the Product Owner as they stand (2026-11-27); a different real code list from the simulator would be a new decision. See the [telemetry contract](../architecture/telemetry-contract.md).

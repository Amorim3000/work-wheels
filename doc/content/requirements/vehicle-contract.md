# WW-25 vehicle contract: hypotheses for Product Owner validation

Jira [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) (US05, register, edit and list vehicles). Implemented on branch `WW-25-vehicle-registration`; **not accepted, not Done**. Every value in the tables below that is marked **PROPOSED** was chosen by the implementer to make the approved acceptance criteria testable. None of them has been confirmed by the Product Owner. Changing one means changing the domain rule, its unit test and, where visible, the Cucumber scenario.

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

## 2. Open specification conflict (N8)

The product specification (item N8) asks for **explicit activation** of a new vehicle. The approved US05 AC1 says a newly registered vehicle is created **in the available state**. This implementation follows AC1: a new vehicle is `AVAILABLE` immediately and there is no activation step. If the Product Owner prefers N8, a new state (for example `INACTIVE`) and an activation operation are needed, and scenario `@TEST_WW-60` changes. **Decision needed.**

## 3. Resource and data

Base path `/api/v1/vehicles`. All calls need a bearer token (401 `UNAUTHENTICATED` without one).

| Operation | Role | Success | Notes |
|---|---|---|---|
| `POST /api/v1/vehicles` | fleet manager | `201`, `Location: /api/v1/vehicles/{id}`, vehicle body | Created `AVAILABLE`, `organizationId` null |
| `GET /api/v1/vehicles` | fleet manager (all), client manager (own organization only) | `200`, bare JSON array | Ordered by identifier |
| `GET /api/v1/vehicles/{id}` | same as list | `200`, vehicle body | Outside the caller's scope: `404`, same as a missing id |
| `PUT /api/v1/vehicles/{id}` | fleet manager | `200`, vehicle body | Full replace of type and attributes |

Employee and technician receive `403 ACCESS_DENIED` on every call.

Vehicle body:

```json
{
  "id": "6f1d3c1e-8a3e-4a1b-9a53-0d1d5d6d4b11",
  "identifier": "WW-TEST-0001",
  "type": "ELECTRIC_BIKE",
  "state": "AVAILABLE",
  "attributes": {"model": "Test-E1", "colour": "green"},
  "organizationId": null,
  "version": 0
}
```

Register request (`state` and `organizationId` are not accepted from the client and are ignored if sent):

```json
{"identifier": "WW-TEST-0001", "type": "ELECTRIC_BIKE", "attributes": {"model": "Test-E1", "colour": "green"}}
```

Edit request (`identifier` is optional and, if present, must equal the stored one; `version` is optional):

```json
{"identifier": "WW-TEST-0001", "type": "ELECTRIC_BIKE", "attributes": {"model": "Test-E2"}, "version": 0}
```

## 4. Hypotheses (PROPOSED, unconfirmed)

| # | Hypothesis | Rationale | Alternative |
|---|---|---|---|
| H1 | Types: `ELECTRIC_BIKE`, `CARGO_BIKE` | README placeholders; no PO list exists | Other or more types; type as reference data instead of an enum |
| H2 | States: `AVAILABLE`, `RESERVED`, `IN_USE`, `MAINTENANCE`, `RETIRED` | Lifecycle of the product specification | Different names, for example `OUT_OF_SERVICE` instead of `MAINTENANCE` |
| H3 | New vehicle starts `AVAILABLE` | Approved US05 AC1; see conflict N8 | `INACTIVE` + explicit activation |
| H4 | Required attribute: `model`, non-blank, at most 80 characters | AC5 needs at least one required attribute to be testable | Other required set (serial number, battery capacity) |
| H5 | Extra attributes allowed: string to string, at most 20 entries, key `[a-z][a-z0-9_]{0,31}`, value at most 120 characters | Keeps the inventory extensible without a schema change | Typed attributes per vehicle type |
| H6 | Identifier: 3 to 64 characters, `^[A-Za-z0-9][A-Za-z0-9._-]*$`, **case-sensitive**, globally unique | Telemetry uses it as `vehicle_id` (MQTT topic safe: no `/`, `+`, `#`, spaces). `WW-1` and `ww-1` are two vehicles | Case-insensitive uniqueness |
| H7 | Identifier is immutable; a different value in the PUT body is `422` on field `identifier` | Telemetry and history refer to it | Allow rename with history |
| H8 | Type may change only while `AVAILABLE`; any other non-retired state returns `409 VEHICLE_TYPE_LOCKED` | A reserved or in-use vehicle of another type would break the booking made for it | Allow type change in every state |
| H9 | Attribute edits are allowed in every state except `RETIRED` (`409 VEHICLE_NOT_EDITABLE`) | Metadata edit must not affect reservation (AC7) | Forbid edits while `RESERVED` or `IN_USE` |
| H10 | Edits never change state or organization; there is no state endpoint in WW-25 | Jira AC7. State changes belong to booking, maintenance and the internal `FleetApi.markUnderMaintenance` | Add `PATCH /state` later |
| H11 | Vehicles are created unallocated; allocation to an organization belongs to US01 and has no endpoint here | Allocation is independent of state (Jira AC5) | Fleet manager allocates at registration |
| H12 | Authorization: create and edit only fleet manager; list and get fleet manager (all) and client manager (own organization); employee and technician none | Matches the four personas; client managers need an inventory view for AC7 | Employees may list the available vehicles of their organization (likely needed by US10) |
| H13 | Optimistic locking: every vehicle has a `version`; `PUT` may carry it, a stale value is `409 VEHICLE_VERSION_CONFLICT`; without `version` the last write wins unless two transactions truly collide | Two fleet managers editing at once | Make `version` mandatory (HTTP `If-Match`) |
| H14 | A vehicle outside the caller's organization is reported as `404`, never `403` | No existence leak (AC7) | `403` |
| H15 | Validation runs before state rules: an invalid edit of a retired vehicle is `422`, a valid one is `409` | Field errors do not depend on state | State first |

## 5. Errors

Shape: `{"code": "...", "message": "...", "fields": [{"field": "...", "message": "..."}]}`; `fields` appears only for validation. `401` and `403` come from the security layer and carry `code` only.

| Status | Code | When |
|---|---|---|
| 422 | `VALIDATION_FAILED` | Invalid or missing identifier, type or attributes (on register or edit); all violations are listed |
| 409 | `VEHICLE_IDENTIFIER_TAKEN` | Identifier exists (enforced by the database `UNIQUE` constraint, so concurrent requests produce one `201` and the rest `409`) |
| 409 | `VEHICLE_NOT_EDITABLE` | Edit of a `RETIRED` vehicle |
| 409 | `VEHICLE_TYPE_LOCKED` | Type change while not `AVAILABLE` |
| 409 | `VEHICLE_VERSION_CONFLICT` | Stale `version`, or a concurrent edit lost the optimistic lock |
| 404 | `VEHICLE_NOT_FOUND` | Unknown id, malformed id, or outside the caller's organization |
| 400 | `MALFORMED_REQUEST` | Body is not valid JSON of the expected shape (an invalid `type` is still `422`, because `type` is read as text) |
| 401 / 403 | `UNAUTHENTICATED` / `ACCESS_DENIED` | No token / wrong role or client manager without a local membership |

Validation error example (`POST` with `"type": "HOVERBOARD"`):

```json
{
  "code": "VALIDATION_FAILED",
  "message": "Vehicle data is invalid",
  "fields": [{"field": "type", "message": "must be one of [ELECTRIC_BIKE, CARGO_BIKE]"}]
}
```

Duplicate example:

```json
{"code": "VEHICLE_IDENTIFIER_TAKEN", "message": "Another vehicle already has this identifier"}
```

Field names for attributes are `attributes.<name>` (for example `attributes.model`), or `attributes` for the entry-count limit.

## 6. Module contract for other modules

Only `pt.ua.workwheels.fleet.api` is visible to other modules (enforced by `ArchitectureTest`): `FleetApi.findByIdentifier(String)` and the idempotent `markUnderMaintenance(UUID)`, which moves `AVAILABLE`, `RESERVED` and `IN_USE` to `MAINTENANCE` and does nothing for `MAINTENANCE` and `RETIRED`. Calling it with an unknown id throws `VehicleNotFoundException` (a `NoSuchElementException`, so callers can catch it without importing the fleet domain).

## 7. What this is not

- No booking, no allocation, no fault tickets and no retirement operation exist: states other than `AVAILABLE` are reachable only through `markUnderMaintenance` or, in tests, by writing the row through the repository.
- The authenticated identities in the tests are synthetic personas signed with a test key; they prove the API authorization rules, not Authentik.
- Client manager to organization resolution uses the existing local `MembershipService` (synthetic data).

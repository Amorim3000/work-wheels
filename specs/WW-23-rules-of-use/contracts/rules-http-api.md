> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](../spec.md) status line.

# Contract: HTTP API for the client manager (Engineering recommendation)

**Producer:** WW-23. **Consumer:** the backoffice frontend (client-manager area). Conventions from ADR 0016, its WW-25 addendum and XD-14: `/api/v1`, RFC 9457 Problem Details with top-level `code`; 401 unauthenticated; 403 role lacks permission; 404 unknown **or outside the caller's tenant** (no data); 409 state-dependent business refusal; 422 `VALIDATION_FAILED` with `fields` only for malformed or out-of-domain input (as in `fleet/adapter/web/VehicleExceptionHandler.java:28-29`). Warnings on success go in `"warnings": [{"code": …, "detail": …}]`.

Authorization: every read and write requires role `CLIENT_MANAGER` and a membership in the resource's organization (Jira AC6; reads restricted by Reviewer decision, RQ-12). ADMIN has no business permissions. Route gates are added to `iam/SecurityConfiguration.java` beside the existing ones (lines 132-137).

| Method and path | Body | Success | Refusals |
| --- | --- | --- | --- |
| `GET /api/v1/organizations/{orgId}/rules` | — | 200 `{maxDurationMinutes, minBatteryPercent, turnaroundMinutes, noShowMinutes, depositAmountCents, depositCurrency, version}` | 403; 404 |
| `PUT /api/v1/organizations/{orgId}/rules` | `{maxDurationMinutes, minBatteryPercent, turnaroundMinutes, noShowMinutes, version}` | 200 new rules | 422 `VALIDATION_FAILED` per field (technical domain now; product limits Pending PO approval, RQ-01..RQ-04); 409 `USE_RULES_VERSION_CONFLICT`; 403; 404 |
| `GET /api/v1/departments/{id}/quota` | — | 200 `{departmentId, configuredQuota, allocatedVehicles, effectiveQuota}` | 403; 404 |
| `PUT /api/v1/departments/{id}/quota` | `{quota}` | 200 same shape as GET | 409 `QUOTA_ABOVE_ALLOCATION` (detail names the allocated count); 422 `VALIDATION_FAILED` (negative, not an integer); 403; 404 |
| `GET /api/v1/departments/{id}/vehicle-types` | — | 200 `{restricted: [..], allowed: [..]}` | 403; 404 |
| `PUT /api/v1/departments/{id}/vehicle-types` | `{restricted: [..]}` (deny-list; `[]` = all allowed) | 200 same shape as GET | 422 `VALIDATION_FAILED` unknown type; 403; 404 |
| `PUT /api/v1/hubs/{id}/rule-capacity` | `{ruleCapacity}` (`null` clears the rule: effective = physical) | 200 `{ruleCapacity, effectiveCapacity, warnings: []}` or with `warnings: [{"code": "HUB_MARGIN_LOW", …}]` | 409 `RULE_CAPACITY_ABOVE_PHYSICAL`; 409 `HUB_CAPACITY_BELOW_OCCUPANCY`; 409 `HUB_CAPACITY_BELOW_FLEET`; 422 `VALIDATION_FAILED` (negative); 403; 404 |

Notes
- `QUOTA_ABOVE_ALLOCATION`, `RULE_CAPACITY_ABOVE_PHYSICAL` and `USE_RULES_VERSION_CONFLICT` are WW-23 codes (named after the resource, like the existing `VEHICLE_VERSION_CONFLICT`; XD-14) (`RULE_CAPACITY_ABOVE_PHYSICAL` maps WW-105's `changeRuleCapacity` outcome `RULE_ABOVE_PHYSICAL`; WW-23 does no pre-check). `HUB_CAPACITY_BELOW_OCCUPANCY`, `HUB_CAPACITY_BELOW_FLEET` and the `HUB_MARGIN_LOW` warning are WW-105's codes (XD-01, XD-03), reused, not redefined. All are configuration refusals, distinct from the booking refusals of ADR 0003.
- Repeating a valid write with the same values returns 200 with the current state (XD-14).
- A hub rule capacity read is part of WW-105's hub resource; no separate GET here.
- OpenAPI is generated from the code (ADR 0016); examples use synthetic data only.

## As implemented (2026-12-12)

- Extra read for the client manager's screen: `GET /api/v1/rules-of-use` → `{organizationId, rules, departments: [{id, name, isDefault, quota, vehicleTypes}]}` for the caller's own organization (the department list WW-22 does not have on this branch yet).
- Path variables are named `{organizationId}`, `{departmentId}`, `{hubId}` in the OpenAPI document.
- 404 codes: `ORGANIZATION_NOT_FOUND` (rules), `DEPARTMENT_NOT_FOUND` (quota, vehicle types; the same code WW-22 uses), `HUB_NOT_FOUND` (rule capacity). A malformed path id is the same 404 as an unknown one.
- The caller's organization comes from their `CLIENT_MANAGER` membership; every request runs under that organization's scope, so another organization's ids are not found (row-level security plus an explicit organization filter on `department` and `organization`, which have no RLS on this branch).
- `PUT …/rules` needs `version` (422 when missing). A body with `depositAmountCents` is accepted and the field is ignored: the deposit is not editable in WW-23 (RQ-05, test-design finding F-06).
- `PUT /hubs/{hubId}/rule-capacity` needs the `ruleCapacity` field (422 when absent); `null` clears. 200 body: `{hubId, ruleCapacity, physicalCapacity, effectiveCapacity, currentCount, version, warnings}`. Refusals also include `HUB_CAPACITY_BELOW_FLEET` with `sumEffectiveCapacity` and `allocatedVehicles`.
- `QUOTA_ABOVE_ALLOCATION` carries `allocatedVehicles` next to the detail.
- `vehicle-types` accepts at most 50 entries; duplicates are merged.
- Malformed JSON: 400 `MALFORMED_REQUEST` (as WW-105).


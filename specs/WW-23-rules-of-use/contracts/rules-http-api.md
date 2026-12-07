> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: HTTP API for the client manager (proposed)

**Producer:** WW-23. **Consumer:** the backoffice frontend (client-manager area). Proposed, pending review. Conventions from ADR 0016 and its WW-25 addendum: `/api/v1`, RFC 9457 Problem Details with `code`, validation 422 `VALIDATION_FAILED` with `fields` (as in `fleet/adapter/web/VehicleExceptionHandler.java:28-29`), another organization's resource answers 404 with no data.

Authorization: every write requires role `CLIENT_MANAGER` and a membership in the resource's organization (AC6). Route gates are added to `iam/SecurityConfiguration.java` beside the existing ones (lines 132-137). Reads: client manager of the organization (RQ-12 may widen this).

| Method and path | Body | Success | Refusals |
| --- | --- | --- | --- |
| `GET /api/v1/organizations/{orgId}/rules` | — | 200 `{maxDurationMinutes, minBatteryPercent, turnaroundMinutes, noShowMinutes, depositAmountCents, depositCurrency, version}` | 404 other organization |
| `PUT /api/v1/organizations/{orgId}/rules` | `{maxDurationMinutes, minBatteryPercent, turnaroundMinutes, noShowMinutes, version}` (+ deposit if RQ-05 allows) | 200 new rules | 422 `VALIDATION_FAILED` per field out of limits `[NEEDS CLARIFICATION: limits RQ-01..RQ-05]`; 409 `VERSION_CONFLICT` stale version; 403/404 |
| `GET /api/v1/departments/{id}/quota` | — | 200 `{departmentId, quota}` | 404 |
| `PUT /api/v1/departments/{id}/quota` | `{quota}` | 200 | 422 `QUOTA_ABOVE_ALLOCATION` (detail names the allocated count); 422 `VALIDATION_FAILED` (lower bound, RQ-07); 403/404 |
| `GET /api/v1/departments/{id}/vehicle-types` | — | 200 `{types: [..]}` (resolved per RQ-08) | 404 |
| `PUT /api/v1/departments/{id}/vehicle-types` | `{types: [..]}` (allow- or deny-list per RQ-08) | 200 | 422 `VALIDATION_FAILED` unknown type; 403/404 |
| `PUT /api/v1/hubs/{id}/rule-capacity` | `{ruleCapacity}` | 200 `{ruleCapacity, warnings: []}` or `{…, warnings: [{"code": "HUB_MARGIN_LOW", …}]}` (BR23 warning, code and shape owned by WW-105 `contracts/hubs-rest-api.md`) | 422 `RULE_CAPACITY_ABOVE_PHYSICAL`; 422 code from the WW-105 BR23 check for "fewer places than allocated vehicles" (code per WW-105 plan); RQ-06 case; 403/404 |

Notes
- Codes `QUOTA_ABOVE_ALLOCATION`, `RULE_CAPACITY_ABOVE_PHYSICAL`, `VERSION_CONFLICT` are proposed names (the margin warning is WW-105's `HUB_MARGIN_LOW`, reused, not redefined). They are configuration refusals, distinct from the booking refusals of ADR 0003.
- A hub rule capacity read is part of WW-105's hub resource (per WW-105 plan); no separate GET here.
- OpenAPI is generated from the code (ADR 0016); examples use synthetic data only.

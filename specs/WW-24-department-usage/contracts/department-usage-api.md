> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# Contract (provided by WW-24): department usage read endpoint

Proposed, pending review (Engineering recommendation). This is the only contract WW-24 owns. Consumed contracts are defined by their owners.

## `GET /api/v1/department-usage`

**Callers:** `CLIENT_MANAGER` (BFF session or bearer token). Every other role gets 403.

**Query parameters**

| Name | Required | Meaning |
| --- | --- | --- |
| `from` | no; with `to` | First day of the period, `YYYY-MM-DD`, Europe/Lisbon, inclusive |
| `to` | no; with `from` | Day after the last day, `YYYY-MM-DD`, Europe/Lisbon, **exclusive** |

When both are omitted, the period is the last full calendar month. The UI resolves every preset (Last 7 days, Last 30 days, This month, Last month, Custom) into `from`/`to`; a custom end date chosen inclusively in the UI is sent as the next day. There is **no organization parameter**; unknown parameters such as `organizationId` are ignored.

**200 response** (`application/json`), example for organization A (`F` = 20) with spec E1, E3, E5, E6:

```json
{
  "asOf": "2026-12-07T10:00:00Z",
  "current": {
    "available": true,
    "departments": [
      { "departmentId": "uuid", "name": "Radiology",  "usage": 3, "effectiveQuota": 3, "configuredQuota": 3, "percentage": 100.0, "state": "FULL" },
      { "departmentId": "uuid", "name": "Logistics",  "usage": 4, "effectiveQuota": 3, "configuredQuota": 3, "percentage": 133.3, "state": "OVER" },
      { "departmentId": "uuid", "name": "General",    "usage": 0, "effectiveQuota": 0, "configuredQuota": 0, "percentage": null,  "state": "NO_CAPACITY" }
    ]
  },
  "historical": {
    "available": true,
    "period": { "from": "2026-11-01", "to": "2026-12-01", "zone": "Europe/Lisbon",
                "fromInstant": "2026-11-01T00:00:00Z", "toInstant": "2026-12-01T00:00:00Z" },
    "departments": [
      { "departmentId": "uuid", "name": "Radiology", "vehicleSeconds": 16200, "completedTrips": 3 }
    ]
  }
}
```

- Spec E4 belongs to organization C (`F` = 4); its manager's `current.departments` holds `{ "name": "Laboratory", "usage": 4, "effectiveQuota": 4, "configuredQuota": 5, "percentage": 100.0, "state": "FULL" }`.
- `state` ∈ `BELOW`, `FULL`, `OVER`, `NO_CAPACITY`. `percentage` is `null` only when `effectiveQuota` is 0.
- When a section's source cannot be read: `{ "available": false }` with no numbers, never 0. The other section is still returned.
- Departments ordered by name; every department appears in both sections (0 when nothing happened). Not paginated (SLO population has 6 departments).
- `vehicleSeconds` is an integer; the UI shows hours with one decimal.

**Errors** (RFC 9457 Problem Details with `code`, ADR 0016, XD-14)

| Status | `code` | When |
| --- | --- | --- |
| 401 | `UNAUTHENTICATED` | No session or token |
| 403 | `ACCESS_DENIED` | Role is not `CLIENT_MANAGER`, or no organization scope |
| 422 | `VALIDATION_FAILED` (with `fields`) | Only one of `from`/`to`; malformed date; `from >= to`; range longer than one year; `from` after today (period entirely in the future) |

No 404 or 409: there is no resource id and nothing is changed.

**Guarantees:** read-only, no row locks; never another organization's data; `usage` is computed by WW-30's BR2 predicate; changing the period never changes `current`.

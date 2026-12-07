> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (provided by WW-24): department usage read endpoint

Proposed, pending review. This is the only contract WW-24 owns. Every contract it consumes is defined by its owner (see the spec's Dependencies table).

## `GET /api/v1/department-usage`

**Callers:** a `CLIENT_MANAGER` session (BFF) or a bearer token. Any other role gets 403. Operator access is pending Q6.

**Query parameters**

| Name | Required | Meaning |
| --- | --- | --- |
| `from` | no, but required together with `to` | Start of the period (inclusive). The format and zone are pending Q3. |
| `to` | no, but required together with `from` | End of the period (exclusive). |

There is **no organization parameter**. The organization always comes from the caller's tenant scope.

**200 response** (`application/json`)

```json
{
  "asOf": "2026-12-07T10:00:00Z",
  "departments": [
    { "departmentId": "uuid", "name": "Radiology", "quota": 2, "currentUse": 2, "level": "FULL" },
    { "departmentId": "uuid", "name": "Pharmacy",  "quota": 3, "currentUse": 0, "level": "BELOW" }
  ],
  "period": null
}
```

When `from` and `to` are given:

```json
  "period": {
    "from": "2026-11-01T00:00:00Z",
    "to":   "2026-12-01T00:00:00Z",
    "departments": [ { "departmentId": "uuid", "...": "fields pending Q2" } ]
  }
```

- `level` is one of `BELOW`, `FULL` or `OVER`. `OVER` is pending Q5.
- `quota` can be `null` ("not set"), pending Q7.
- A value whose source cannot be read is returned as `null`, with `"unavailable": true` on that department. It is never returned as 0.
- Departments are ordered by name.
- The response is never paginated: the SLO population has 6 departments across 3 organizations (Spec §4.2).

**Errors** (RFC 9457 Problem Details with `code`, ADR 0016)

| Status | `code` | When |
| --- | --- | --- |
| 401 | `UNAUTHENTICATED` | No session or token |
| 403 | `ACCESS_DENIED` | The role is not `CLIENT_MANAGER`, or the caller has no organization scope |
| 422 | `VALIDATION_FAILED` | Only one of `from` or `to` is given, `from >= to`, or the period is longer than the maximum (Q3) |

**Guarantees**

- The endpoint is read-only: no write and no row lock.
- It never returns data from another organization.
- `currentUse` uses the same predicate as booking's BR2 enforcement.

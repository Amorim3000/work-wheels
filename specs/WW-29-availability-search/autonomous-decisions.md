# WW-29 autonomous decisions — pending PO validation

This register contains only decisions made in this implementation session. The PO's decisions on PR #122 (RQ-01/02/03/04/05/12/19/22/23 and no per-department type eligibility) are already approved and are not represented as autonomous approvals here.

| ID / category | Problem | Alternatives | Provisional decision and reason | Impact, risk and tradeoff | Affected files/components | If rejected |
|---|---|---|---|---|---|---|
| AD-29-01 / UX and API | RQ-11's optional options route has no recorded acceptance. The search form needs vehicle types. | Add `/availability/options`; use the catalogue values already shown by the booking form. | Use the three catalogue values shown by the existing booking page for the first implementation. This avoids an additional endpoint while the route contract remains undecided. | The form can drift if the catalogue changes; the backend still validates types against the authoritative catalogue. | `app/frontend/src/pages/Availability.tsx`, REST contract FR-020. | Add the options endpoint and make both forms consume it; no search rule changes. |

## External approvals and formal status

The spec, plan, test oracles and WW-44 split still need independent PO/QA review as recorded in `tasks.md` and `traceability.md`. This session does not claim that approval or any Xray execution.

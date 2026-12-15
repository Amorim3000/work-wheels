# Independent AI review — WW-29

Reviewer: independent Codex subagent, 2026-12-15. This is advisory and does not replace human approval. Dispositions below are by the implementation author; verify them against the final code and test evidence.

| Finding | Severity | Evidence | Disposition | Verification |
|---|---|---|---|---|
| Internal vehicle UUID exposed | P1 | `SearchAvailability.Vehicle` | Accepted; removed `id` from public result | `AvailabilitySearchIT.listsOnlyBookableFutureVehicleAndHidesInternalId`, pending rerun |
| Form field errors discarded; no booking handover | P1 | `api.ts`, `Availability.tsx`, `Bookings.tsx` | Accepted; preserved validated `fields`, rendered them by inputs, wired prefill into booking form | Frontend tests/build passed for fields; E2E pending |
| Incomplete AC and tenant integration coverage | P1 | `AvailabilitySearchIT` | Accepted; added vehicle and two-tenant cases; AC2/AC3/AC4 still pending | Integration rerun pending |
| Duplicate telemetry read | P2 | `SearchAvailability.search` | Accepted; carried `observedAt` in WW-30's shared `BatteryFacts` and mapped from one batch | Unit test passed; integration rerun pending |
| Alternative buttons did not search | P2 | `Availability.tsx` | Accepted; button now launches a new search with the selected start/hub | E2E pending |
| Stale department type eligibility text | P2 | spec, contract, test design | Accepted; corrected principal requirements and affected scenarios; final doc audit pending | `rg` check and docs build pending |

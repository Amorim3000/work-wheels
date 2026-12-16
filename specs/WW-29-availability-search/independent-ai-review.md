# Independent AI review — WW-29

Reviewer: independent Codex subagent, 2026-12-15. This is advisory and does not replace human approval. Dispositions below are by the implementation author; verify them against the final code and test evidence.

| Finding | Severity | Evidence | Disposition | Verification |
|---|---|---|---|---|
| Internal vehicle UUID exposed | P1 | `SearchAvailability.Vehicle` | Accepted; removed `id` from public result | Isolated-composition `AvailabilitySearchIT` passes; DTO serialization assertion included (17 integration tests total) |
| Form field errors discarded; no booking handover | P1 | `api.ts`, `Availability.tsx`, `Bookings.tsx` | Accepted; preserved validated `fields`, rendered them by inputs, wired prefill into booking form | `make frontend-build`: 22/22 Vitest tests, TypeScript and Vite build pass; full isolated E2E 123/123 passes, including booking handoff |
| Incomplete AC and tenant integration coverage | P1 | `AvailabilitySearchIT` | Accepted; added full field/time boundaries, access-role negatives, hidden vehicle/hub, same 404 for foreign/unknown hubs, and RLS no-scope negative control | Latest isolated targeted suite passes 17/17 `AvailabilitySearchIT`; 19 unit methods pass |
| Duplicate telemetry read | P2 | `SearchAvailability.search` | Accepted; carried `observedAt` in WW-30's shared `BatteryFacts` and mapped from one batch | Shared-domain tests and isolated availability integration suite pass; source confirms a single batch read |
| Alternative buttons did not search | P2 | `Availability.tsx` | Accepted; button now launches a new search with the selected start/hub | Frontend suite passes; full isolated E2E 123/123 passes, including the empty-state retry |
| Stale department type eligibility text | P2 | spec, contract, test design | Accepted; corrected requirements and affected scenarios to reflect no department eligibility in MVP | Strict `make docs-build` passes; `rg` audit is included in final closeout |
| Results could be handed to booking after form values changed | P1 | `Availability.tsx` | Accepted; bind actions to exact searched hub/type/start/duration snapshot and require re-search after edits | Unit regression test passes; full isolated E2E 123/123 passes with edit → hidden handoff → re-search → handoff |

## Review status

All accepted code dispositions above have targeted passing local evidence. The latest full integration suite and Playwright/axe execution are isolated-composition checks, not checks against the exact branch (which still lacks several dependency APIs). Review remains advisory; human code review and QA sign-off are pending.

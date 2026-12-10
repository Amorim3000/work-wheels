# WW-34 evidence

Measured on 2026-12-07 at the head of branch `WW-34-Technician-ticket-list` (stacked on WW-116, after the independent review fixes and the merge of WW-116 head `de0866e`). No Xray result exists and none is claimed; the Xray Tests of the criteria exist (scenarios are tagged with the atomic Tests WW-146 to WW-150; the umbrella WW-49 stays linked to the story).

- `make verify` exit 0: `spotless:check`, Prettier, `tsc --noEmit`, Ruff, one `mvn verify` with **365 unit and 210 integration/Cucumber tests, 0 failures**, 59 frontend tests, strict MkDocs build.
- `make e2e`: **70 of 70 passed** (includes the WW-116 tests), including 5 new tests in `technician-tickets.spec.ts` on a 390 x 844 viewport (own tickets and order, detail, grouping by hub, API refusals, axe scan) and the new row of the authorization matrix. The first axe scan found a real defect (`label-content-name-mismatch`: the "Details" button's accessible name did not contain its visible text); fixed by naming it "Details for <vehicle>, <priority>".
- New automated tests: `TicketOrderTest` (4, incl. 40 tickets in 25 shuffles), `TechnicianTicketServiceTest` (14, incl. BR5 boundary: exactly the limit is fresh, one second over is stale), `TechnicianTicketApiIT` (13, role matrix, 404 identical for another technician's, unassigned and unknown ids, `?technician=` ignored), Cucumber `technician-tickets.feature` (9 scenarios and examples), vitest (9 new).
- D4 (stale reading) is no longer a setting: the Product Owner decided on 2026-12-09 that BR5 applies (unknown for decisions, last value kept with its age), and the `stale-reading` alternative was removed on 2026-12-10. `TechnicianTicketServiceTest` pins it (`br5AStaleReadingIsFlaggedButKeepsItsLastValuesAndFaultCodesForDiagnosis`) and `ticketFormat.test.ts` pins the wording.

## Not done / for people
- Independent Opus 5.5 review done (read-only); its findings and answers are rows W34-F-01 to W34-F-08 in `doc/content/qa/ai-log.md`. The counts above were measured after those fixes.
- Xray: the five atomic Tests exist (AT-US14-AC1 to AC5 = WW-146 to WW-150, created by the owner from the generated CSV) and the scenarios are tagged with them; the umbrella WW-49 stays linked to the story. No Xray execution result exists yet.
- Product Owner confirmation of decisions W34-D1 to W34-D6 (spec.md).
- No manual pass on a real phone has been done.

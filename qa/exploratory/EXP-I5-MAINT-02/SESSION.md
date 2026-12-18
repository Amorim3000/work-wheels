# EXP-I5-MAINT-02 — Session sheet (draft for QA signature)

- **Charter:** [charter.md](charter.md), approved by Nuno Costa on 2026-12-18.
- **Tester:** Claude Code (Opus 5.5), directed by Nuno Costa. D18: a person must reproduce every candidate defect before it goes to Jira.
- **Commit tested:** `207b4f1` (`main`), on an isolated stack `ww-exp5` with fresh volumes and synthetic data.
- **Time:** 12:05–12:20 UTC, about 15 of the 45 minutes.
- **Actions:**
  - created a second technician through the real invitation and activation flow;
  - 3 browser contexts and 6 tabs;
  - about 40 UI actions and 20 API calls;
  - 10 pages measured at 360 px;
  - 45 Tab presses.
- **Evidence:** `evidence/probes-ui.spec.ts` (the probe as run, from `app/e2e/tests`); `evidence/observations.txt` (raw output; the Authentik sign-in URL is masked).

## Results by charter risk

| Risk | What was done | Observed | Oracle | Result |
|---|---|---|---|---|
| S1 Stale tabs, fleet manager | Tab A assigns Carlos; stale tab B then assigns the second technician | B shows "Someone else changed this ticket. Reload the list and try again."; Carlos stays assignee, version 1 | WW-116 edge case (409 on a stale version) | Conforms |
| S1 Stale tabs, technician | Tab A starts work; stale tab B presses Start; A resolves; stale B presses Resolve | B shows "Work started." and then "Ticket resolved…"; the history is OPENED, ASSIGNED, IN_PROGRESS, RESOLVED, with no duplicate | WW-35 AC4 (a retried update adds no history) | Conforms. See Q-02 on the wording |
| S2 Reassignment | ASSIGNED: Carlos → second technician. IN_PROGRESS: Carlos → second technician | ASSIGNED: 200. Carlos no longer lists it and gets 404 by id; the second technician's screen lists it. IN_PROGRESS: 409 `TICKET_NOT_ASSIGNABLE` | WW-116 FR-007, WW-34 AC1, AC5 | Conforms |
| S3 Phone width (360 px) | 10 pages across 5 roles | 0 px overflow except **Fleet → Vehicles +393 px** and **Fleet → Maintenance +498 px** (`/app/fleet/hubs` and `/app/fleet/dashboard` are not routes; the sections are Overview, Vehicles, Maintenance, Organizations, People) | No explicit phone requirement for the fleet area. The team's own fixes for the same pattern (`styles.css`: "overflowed a phone screen", `.panel.dashboard`, `.panel.hubs`) | **F-02** |
| S4 Keyboard | 45 Tab presses on Fleet → Maintenance | Every focus stop has an accessible name and a visible focus style. The order is bar → area links → form fields in visual order. The only stop without an outline is `<body>`, where focus wraps around | WCAG 2.4.3, 2.4.7, 4.1.2 | Conforms |

## Findings (candidates; a person must reproduce each before any Jira bug)

| ID | Observation | Steps | Expected | Severity (proposed) |
|---|---|---|---|---|
| F-02 | Fleet → Vehicles and Fleet → Maintenance are wider than a 360 px phone (+393 px, +498 px), so the whole page scrolls sideways. The tables already sit in `table-wrap`, but their `.panel` grid item keeps its content's minimum width. This is the cause already fixed for `.panel.dashboard`, `.panel.hubs` and, in #157, `.panel.members` | Sign in as `ines.duarte` with a 360×740 viewport; open Fleet → Vehicles, then Fleet → Maintenance; scroll sideways | Like the other areas: the page fits, and only the table scrolls inside its panel | Low or medium, depending on Q-03 |

## Questions (no outcome predicted)

- **Q-02 (UX, owner Nuno/PO):** a stale technician tab that presses Start or Resolve on a ticket the other tab already changed says "Work started." or "Ticket resolved." with no hint that this was already done. The behaviour is correct (an idempotent retry, WW-35 AC4). Should the message say "already started" or "already resolved"?
- **Q-03 (PO):** must the fleet area work on a phone? The product baseline has no phone requirement for it. The technician area is "phone first" (WW-35). If yes, F-02 is a defect; if not, it is a nice-to-have. A general `.panel { min-width: 0 }` would fix all such panels at once instead of one class at a time.

## Not covered

Screen-reader announcements (only the roles and names were checked); a technician who is deactivated while holding tickets; reassignment after a version conflict in the UI.

## Observations by Nuno Costa during reproduction (2026-12-18)

- O-01: the area menu (Overview, Vehicles, Maintenance, …) is a sideways-scrolling bar on a phone, so options are hidden and hard to reach. On a desktop the side menu works but looks unpolished. UX improvement, owner PO (depends on Q-03 for the phone part).
- O-02: even without F-02, the vehicle table has too many columns for a 360 px phone. A card or reduced-column layout would be needed on narrow screens. Depends on Q-03.

## Signature

- Approved charter: Nuno Costa, 2026-12-18
- Reviewed this sheet and the evidence: Nuno Costa, 2026-12-18
- F-02 reproduced by a person: Nuno Costa, 2026-12-18, reproduced on 207b4f1 at 360×740 (Fleet → Vehicles: the Inventory panel and its note are cut at the right edge, the page scrolls sideways)

# Tasks: WW-34 — Technician ticket list

- [ ] T001 Spec and plan agreed. **Milestone 1:** owner creates the Jira branch link and sets the issue to *Em Progresso* (a local branch `WW-34-Technician-ticket-list` already exists, stacked on WW-116). *(Checked 2026-12-18: no recorded approval of spec and plan; implementation merged after review in #105.)*
- [x] T002 Tests first: `TicketOrderTest`, `TechnicianTicketServiceTest`, `TechnicianTicketApiIT`, feature + steps, vitest helpers, e2e.
- [x] T003 Backend: ordering, repository query, service, controller, routes, configuration.
- [x] T004 Frontend: `MyTickets`, grouping, detail, helpers.
- [x] T005a `make verify` and `make e2e` green at the head (see evidence.md).
- [x] T005b Independent AI review; findings in `doc/content/qa/ai-log.md`. *(Checked 2026-12-18: AI log §11; human dispositions still pending.)*
- [x] T006 [HUMAN] Atomic Xray Tests created from the CSV; keys given; scenarios retagged; PR; review; merge. Agents do none of these. *(Checked 2026-12-18: Tests WW-146 to WW-150 tag `maintenance/technician-tickets.feature`; #105 approved by Francisco and merged on 14 Dec.)*

# Tasks: WW-35 — Start and resolve maintenance tickets

- [ ] T001 Spec and plan agreed. **Milestone 1:** owner creates the Jira branch link and sets the issue to *Em Progresso* (a local branch `WW-35-update-and-resolve-maintenance-tickets` already exists, stacked on WW-34). *(Checked 2026-12-18: no recorded approval of spec and plan; implementation merged after review in #106.)*
- [x] T002 Tests first: domain transitions, `TicketWorkServiceTest`, fleet release (`VehicleTest`, `FleetApiIT`), `TicketResolutionApiIT`, `TicketEventTenantIsolationIT`, feature + steps, vitest helpers, e2e and authorization rows.
- [x] T003 Backend: migration, domain, repository and lock, fleet release, service, controllers, routes, settings.
- [x] T004 Frontend: actions, messages and history in `MyTickets`, helpers.
- [x] T005a `make verify` and `make e2e` green at the head (see evidence.md).
- [x] T005b Self-review recorded in `doc/content/qa/ai-log.md`; independent review by the coordinator. *(Checked 2026-12-18: AI log §12 and §13; human dispositions still pending.)*
- [x] T006 [HUMAN] Atomic Xray Tests created (AT-US15-AC1 to AC5 = WW-159 to WW-163) and scenarios retagged (done 2026-12-07); PR, review, merge remain with the humans. *(Checked 2026-12-18: #106 approved by Francisco and merged on 15 Dec, then #136.)*

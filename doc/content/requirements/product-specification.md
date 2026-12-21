# Work Wheels: product specification report

!!! note "Dated snapshot (v1, 2026-11-25): not the authority"
    The current Product Specification is the Google Doc linked from the [information ownership](../development/information-ownership.md) page. This Markdown is the source of the archived checkpoint PDF in `docs/` and is not edited as policy. Current requirement identifiers: [product baseline](../requirements/product-baseline.md).

    **Older snapshot: do not cite section numbers from this copy.** Its numbering does not match the numbered sections of the current Google Doc. Take numbered spec references (and QA Manual ones) only from the Google Docs.


| Item | Value |
| --- | --- |
| **Version** | v1, 2026-11-25 (first draft 2026-11-19) |
| **Jira** | [WW-53](https://work-wheels-tqs.atlassian.net/browse/WW-53) · architecture input [WW-54](https://work-wheels-tqs.atlassian.net/browse/WW-54) |
| **Iteration** | I2 (17 to 24 Nov 2026) |
| **Review status** | Reviewed and accepted by the product owner on 2026-11-24 (PR #38) and 2026-11-25. Product-owner decisions are recorded in Appendix B and in ADRs 0010 to 0017. |
| **Language** | English throughout |
| **Editable source** | `doc/content/requirements/product-specification.md` and `diagrams/*.mmd` in the repository; build with `doc/tools/build-spec-pdf.mjs` |

**How to read the labels.** Every requirement, rule and figure carries one of these tags so that facts are not mistaken for plans.

| Tag | Meaning |
| --- | --- |
| **E** | *Explicit*: stated in the TQS 2026/27 assignment guidelines v2026-11-17 (section given) |
| **D** | *Decision*: accepted ADR (0001 to 0017), the team's approved concretization (service pools) or a product-owner decision recorded in Appendix B |
| **P** | *Proposed*: a proposal in this document that is not yet scheduled (draft stories N1 to N9) |
| **H** | *Hypothesis*: a working assumption not yet confirmed by the product owner or the teaching staff |
| **I** | *Implemented on `main`*: exists in the repository today, with the file as evidence |

Status words are separate from tags: **covered** (a user story exists), **partial**, **missing** (no story), **implemented** (code on `main`). As of this version, the only **I** items are the walking skeleton listed in section 1.2.

# 1 Introduction

## 1.1 Overview of the project

Work Wheels is a fleet-as-a-service platform for institutional **service pools**: an operator supplies electric bikes and cargo bikes plus managed services (maintenance, relocation, battery management) to a client organization under a contract with service levels. The fictional client used throughout is **Hospital da Ria**; the fictional operator is **Work Wheels**. Employees of the client book vehicles at hubs for work trips, the client sets rules of use and department quotas, and the operator keeps the fleet available. **D**

The concretization is "service pools" (assignment §3.3): the business logic worth testing is overlapping bookings and quotas per department. **D** Telemetry comes from a separate simulator and affects what can be booked (for example a low battery). **E** §4.1, §4.4

## 1.2 Known limitations

- **Nothing in the product is delivered yet.** On `main` the repository contains a Spring Boot status and health endpoint, a React placeholder page, a PostgreSQL container the backend does not use, an anonymous Mosquitto broker and a publish-only simulator (3 vehicles, one hub). There is no persistence, booking, billing, telemetry consumer, hub, trip, KPI or deployed environment. **I** `app/compose.yml`, `StatusController.java`, `app/simulator/simulator.py`
- **Authentication** (Authentik stack and an OIDC resource server) is in PR #43, which is not merged. It is not on `main` and is not counted as delivered.
- **I1 draft missing.** The assignment asks for a Product Specification draft after I1. No such draft exists in `docs/` or its Git history (it held only epics, personas, user stories, ADRs and the diagram). This v1 is therefore a new document, not an update.
- **Guidelines version.** The text used is v2026-11-17 from a local `.docx`. Compared with v2026-11-03 only the wording of AI4 and §6.2 differs; §4 and §5, on which this document relies, are identical.
- **No stakeholder was interviewed.** Personas and scenarios are the team's fictional constructions; parameters marked **H** (thresholds, rates, time limits) are unconfirmed.
- **SLOs are agreed (ADR 0017) but unverified.** A guarded k6 booking-flow script is on `main` (PR #40) but has not been executed, because the booking API does not exist yet; none of the objectives in section 4.2 is measured.
- **Jira roadmap view and velocity charts** are not embedded; no screenshot is fabricated. Link the Jira timeline when it is configured.
- **Mandatory capabilities without a user story** (hubs, start and end of use, user dashboard, deposit and overtime, registration and roles, KPIs and technical metrics; section 2.5). They are drafted here but **not created in Jira**, so that I2 is not silently enlarged.

## 1.3 References and resources

- TQS 2026/27 *Project assignment guidelines*, v2026-11-17 (§3 concept, §4 MVP, §5 practices, §7 schedule).
- Repository documentation: [architecture overview](../architecture/index.md), [components and boundaries](../architecture/components.md), [architecture audit](../architecture/audit.md), [technology rationale](../architecture/technology-rationale.md), the [ADR register](../architecture/decisions/index.md), [personas](personas.md), [epics](epics.md) and the [15 user stories](user-stories/index.md).
- Jira project [WW](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog) with Xray Test issues ([traceability](../development/traceability.md)).
- Standards and components named in the design: OpenID Connect (authorization code with PKCE), MQTT, JSON, Spring Boot, PostgreSQL. A GBFS feed is a planned extension after the MVP core (ADR 0017).

# 2 Product concept and requirements

## 2.1 Vision statement

*For* institutions that run work trips from shared sites, *who* lose time and money on private cars, expense claims and unmanaged pool vehicles, *Work Wheels* is a managed light-mobility service *that* lets staff find, book and use a vehicle at a hub in under a minute, lets the client share the fleet fairly across departments, and lets the operator keep vehicles available within an agreed SLA. *Unlike* a spreadsheet or phone coordination, rules (overlap, quota, maximum duration, battery) are enforced by the system and every refusal has a reason.

Key features, all within the assignment's common MVP core (§4.1) **E**:

1. Hubs, vehicles and a vehicle lifecycle managed by the operator.
2. Search by hub and type, booking for a period or immediate use, and end of use at a hub, for end users.
3. Client rules of use, department quotas and business and technical KPIs for the client manager.
4. Maintenance tickets with an SLA deadline, assigned to technicians.
5. Deposit and overtime charge in a payment sandbox, shown on the user's dashboard.
6. Registration, authentication and role-based access.
7. Telemetry from a separate simulator that is reflected in vehicle state.

**Out of scope (§4.3, E):** invoicing the institutional client (B2B billing), real vehicle or IoT hardware, native mobile apps, hub telemetry and real payments. Charges recorded against a department are an attribution inside a sandbox ledger and are **not** B2B invoicing ([ADR 0009](../architecture/decisions/0009-charge-ledger-scope.md), D).

**Valued extensions (not required by §4.1):** observability dashboards (D6), GBFS feed, geofencing, notifications, maps, photos. They are **planned after the MVP core**; the order is not fixed ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md), D). Until notifications exist, user warnings (BR13) are shown in the app.

## 2.2 Personas and scenarios

Full persona sheets are in [personas](personas.md). Roles map to the assignment's actors (§3.2): end user, service operator, field technician (part of the operator organization), client manager and platform admin. They are **separate roles** in the system; one person may hold several (Inês is operator and admin), but admin rights are never implied by another role ([ADR 0014](../architecture/decisions/0014-browser-sign-in-and-account-provisioning.md), D).

| Persona | Organization | Assignment actor | Core value |
| --- | --- | --- | --- |
| Marta Oliveira, physiotherapist | Hospital da Ria | End user | Book a vehicle for a slot in under a minute and end the trip at the nearest hub |
| Rui Tavares, mobility and facilities manager | Hospital da Ria | Client manager | Share vehicles fairly across departments and see usage |
| Carlos Mendes, field technician | Work Wheels | Field technician | Receive tickets with vehicle, location, fault and SLA deadline |
| Inês Duarte, fleet manager and platform admin | Work Wheels | Service operator and platform admin | Right vehicles in the right hubs, no SLA breach, manage accounts |

**Scenario S1, Marta (core).** Marta has a home visit at 14:00. She signs in and asks for an e-bike at the Outpatient Clinic hub, starting at 14:00, for 2 hours. The system accepts because an e-bike is free for the whole period and Rehabilitation is below its quota, and assigns her e-bike #12. At 14:00 she starts the use at the hub (the system confirms the battery is above the minimum), rides, and ends it at the Main Building hub. Her dashboard shows the trip and its charges: the deposit was held when the trip started and released because she returned on time. **E/D**

**Scenario S2, Marta (refusal).** A colleague from Rehabilitation holds the last quota slot. Marta's request is refused with `QUOTA_EXCEEDED` and the system proposes the next free slot. **D** ADR 0003, US10

**Scenario S3, Rui.** Rui sets the maximum booking duration, which vehicle types each department may use, and how many vehicles each hub holds. At month end he opens utilization per department and the technical metrics to check the operator's SLA. **E** §4.1

**Scenario S4, Carlos and Inês.** A vehicle reports a fault code. The platform sets it to maintenance, opens one ticket with an SLA deadline, reassigns its future bookings to equivalent vehicles (BR20) and shows Inês the open ticket. She assigns it to Carlos; he moves it to in progress, repairs the vehicle and resolves it, which returns the vehicle to available. **E/D** §4.1, US08, US14, US15

## 2.3 Project roadmap and priorities

Iterations follow the assignment schedule (§7). The mapping of epics to iterations is a **plan (H)**, not a commitment; Jira remains the source of truth.

| Iteration | Dates (P1/P2) | Assignment focus | Proposed Work Wheels content |
| --- | --- | --- | --- |
| I1 | from 10 Nov | Personas, stories, architecture, walking skeleton | Done: personas, 15 stories, 7 ADRs, skeleton and CI (PR #22, #23). The specification draft is missing (section 1.2) |
| I2 | from 17 Nov | First core stories, simulator integration, quality gate, Xray, SLOs, QA Manual v1 | Jira sprint goal: first verifiable core story (WW-25), MQTT simulator integration, blocking quality gate, real Xray evidence, this specification and architecture reconciliation |
| I3 | from 24 Nov | CD, complete API, persistence, integration tests | Organization, hub and vehicle persistence; authentication on `main`; booking with overlap and quota |
| I4 | from 1 Dec | MVP with representative data, k6 against SLOs, E2E, valued practices | Trips, charges, dashboards and KPIs; load test; optional Prometheus (ADR 0008) |
| I5 | from 8 Dec | Stabilize, finish both reports and AI analysis, tag v1.0 | Fixes, final reports, demo (presentation 15 or 18 Dec) |

Priorities use MoSCoW over the requirements in section 2.4: **Must** = §4.1 expected scope; **Should** = team stories that support the concretization; **Could** = valued extensions.

## 2.4 Functional requirements

Status columns: **Story** = existing user story; **Impl.** = code on `main`. Draft stories marked N1 to N9 are in section 2.5.

| ID | Requirement | Tag | Priority | Story | Impl. |
| --- | --- | --- | --- | --- | --- |
| FR-U1 | An end user finds available vehicles by **hub and type** for a time slot | E §4.1 | Must | US09 (partial: department and slot, no hub or type), N1 | none |
| FR-U2 | An end user books a vehicle for a period | E §4.1 | Must | US10 | none |
| FR-U3 | An end user starts an **immediate use** | E §4.1 | Must | US10 AC1 (creation), N2 (start of use) | none |
| FR-U4 | An end user **ends the use at a hub** | E §4.1 | Must | **missing**, N2 | none |
| FR-U5 | A user modifies or cancels a future booking | D | Should | US11 | none |
| FR-U6 | A user dashboard shows active and past uses **and charges** | E §4.1 | Must | **missing**, N3 | none |
| FR-U7 | A user reports a faulty vehicle | D | Should | US12 | none |
| FR-O1 | The operator registers and edits vehicles | E §4.1 | Must | US05 | none |
| FR-O2 | The operator **registers hubs** | E §4.1 | Must | **missing**, N1 | none |
| FR-O3 | The operator manages the lifecycle (available, reserved, in use, maintenance, retired) including **activating and deactivating** | E §4.1 | Must | US06 (monitoring only), N8 | none |
| FR-O4 | Maintenance tickets with an **SLA deadline** are opened and **assigned to a technician** | E §4.1 | Must | US08, US12 (creation); US13 (assignment of relocation only), N7 | none |
| FR-O5 | An operator dashboard shows fleet status and **open tickets** | E §4.1 | Must | US06 (fleet counts), N6 (open tickets) | none |
| FR-O6 | A technician lists, updates and resolves tickets | E §3.2 | Must | US14, US15 | none |
| FR-O7 | The operator creates organizations and allocates vehicles; relocates vehicles between organizations | D | Should (lowest, ADR 0017) | US01, US13 | none |
| FR-O8 | Vehicles move **between hubs** (§3.1 managed service) | E §3.1 | Should | **missing** (US13 covers organizations only), N1 | none |
| FR-C1 | The client defines **rules of use**: maximum duration, who may use which vehicles, vehicles held per hub | E §4.1 | Must | US03 (duration, quotas), N9 (vehicle eligibility, hub capacity) | none |
| FR-C2 | The client sets department quotas and views usage against them | D | Must | US03, US04 | none |
| FR-C3 | The client manages departments, employees and roles | D | Must | US02 | none |
| FR-C4 | Business KPIs: utilization, availability against the SLA, uses per day, time to repair | E §4.1 | Must | US04 (quota usage only), N6 | none |
| FR-C5 | Technology metrics: API latency, error rate, telemetry lag | E §4.1 | Must | **missing**, N6 | none |
| FR-M1 | Registration and authentication | E §4.1 | Must | **missing**, N5 | PR #43, not merged |
| FR-M2 | Role-based access for end user, operator (including technician), client manager and **admin** | E §4.1 | Must | US02 (client roles), N5 (admin) | PR #43, not merged (no ADMIN role) |
| FR-M3 | The platform admin manages accounts and monitors platform health | E §3.2 | Should | N5, N6 | `/actuator/health` only |
| FR-P1 | A **deposit** is processed in a payment sandbox or simulated gateway | E §4.1 | Must | **missing**, N4 | none |
| FR-P2 | An **overtime charge** is processed in the same way | E §4.1 | Must | **missing**, N4 | none |
| FR-T1 | Telemetry is consumed from the simulator through one integration interface | E §4.4 | Must | US08 (consumption implied); I2 sprint goal | simulator publishes only |
| FR-T2 | Telemetry is reflected in vehicle state (for example, low battery cannot be booked) | E §4.1 | Must | US08 | none |
| FR-T3 | Vehicle detail shows latest telemetry and history | D | Should | US07 | none |
| FR-T4 | The simulator is a separate container; replacing it changes only the adapter | E §4.4 | Must | none (technical, ADR 0006) | container exists |

**Coverage summary** (29 requirements): **10** are covered by an existing story (FR-U2, U5, U7, O1, O6, O7, C2, C3, T2, T3); **9** only partially (FR-U1, U3, O3, O4, O5, C1, C4, M2, T1); **10** have no story (FR-U4, U6, O2, O8, C5, M1, M3, P1, P2, T4). **None is implemented on `main`.** Only skeleton pieces exist: the health endpoint behind FR-M3, the simulator container behind FR-T4 and the telemetry publisher behind FR-T1.

## 2.5 Story audit and draft backlog

The 15 stories were audited against §4.1. They are well formed (Given/When/Then, tenancy and concurrency cases) but were written around the quota and maintenance logic, so the hub, trip, payment, dashboard and KPI parts of §4.1 are missing. The drafts below are **proposed, not created in Jira**; they need a product-owner decision on priority, size and iteration. Acceptance criteria are starting points for Gherkin.

| Draft | Persona | Story | Acceptance criteria (summary) | Covers |
| --- | --- | --- | --- | --- |
| **N1** Hubs and search by hub and type | Inês, Marta | As an operator I register hubs with a capacity; as an end user I search vehicles by hub, type and slot | Given a hub with capacity 5, when a sixth vehicle is assigned, then it is refused. Given vehicles of two types at two hubs, when Marta filters hub A and "cargo bike", then only matching available vehicles appear | FR-O2, FR-U1, FR-O8 |
| **N2** Start and end use | Marta | As an end user I start my booked or immediate use and end it at a hub | Given a confirmed booking whose window has opened, when Marta starts, then the trip is in progress and the vehicle in use. Given an in-progress trip, when she ends it at a hub with free capacity, then the vehicle is available at that hub. Given a hub at capacity, when she tries to end there, then she gets 15 extra minutes without overtime and the nearest hub with space is shown (BR24) | FR-U3, FR-U4 |
| **N3** User dashboard | Marta | As an end user I see my active and past uses and my charges | Given two completed trips and one active, then the dashboard lists three uses, always with their charges shown minimally: a trip without overtime reads "no charge", overtime appears on its trip labelled "billed to department", and the deposit hold and release are not listed as two lines (ADR 0012); another user's trips never appear | FR-U6 |
| **N4** Deposit and overtime | Marta, Rui | As a client I want a deposit held and an overtime charge applied, processed in a sandbox | Given a trip that starts, then one deposit hold is recorded even on retry; given the trip ends at a hub, the hold is released; given the operator closes the trip after recovering the vehicle, the deposit is captured. Given a trip that ends after planned end plus grace, then one overtime charge is recorded. Given a gateway timeout, then the ledger shows pending and a retry creates no second charge | FR-P1, FR-P2 |
| **N5** Registration, login, roles | all | As a user I register with my organization's e-mail domain or by invitation from the client manager, sign in, and receive a role; as admin I manage accounts | Given an e-mail outside the organization's domain and no invitation, registration is refused. Given no session or token, protected endpoints return 401. Given an end-user session, an operator endpoint returns 403. Given a cookie request without the CSRF token, it is refused. Given the admin role, accounts can be created and deactivated (ADR 0014) | FR-M1 to FR-M3 |
| **N6** KPIs and operator dashboard | Rui, Inês | As a client manager I see utilization, availability against the SLA, uses per day and time to repair plus technical metrics; as operator I see fleet status and open tickets | Given seeded data, then each KPI equals its formula in ADR 0013 (utilization = time in use ÷ time active; availability = time available ÷ time active; uses per active vehicle-day; mean time to repair = ticket opened to resolved); tenant filter applies; technical metrics show "unavailable" rather than 0 when the source is down | FR-C4, FR-C5, FR-O5 |
| **N7** Ticket SLA and assignment | Inês, Carlos | As an operator I give every ticket an SLA deadline and assign repair tickets to a technician | Given a ticket of priority P, then its deadline is creation plus the SLA for P. Given an unassigned ticket, when Inês assigns Carlos, then it is in his list | FR-O4 |
| **N8** Vehicle activation and retirement | Inês | As an operator I activate, deactivate and retire vehicles | Given an available vehicle with no future bookings, when deactivated, then it is not offered. Given a vehicle with future bookings, then deactivation reassigns them to an equivalent vehicle and notifies the user only when none exists (ADR 0013). A new vehicle is created inactive. A retired vehicle never returns | FR-O3 |
| **N9** Client rules: eligibility and hub capacity | Rui | As a client manager I define which departments may use which vehicle types and how many vehicles each hub holds | Given a rule excluding cargo bikes for Administration, then they are not offered to its members. Given hub capacity 5 and 6 allocated, the rule is refused | FR-C1 |

Where existing stories need changes rather than additions: **US05 AC1** says a new vehicle is created *available*; per the product-owner decision (Appendix B) a new vehicle is created *inactive* until the operator activates it (N8). **US09 and US10** let the user pick a vehicle from a list; per the product-owner decision the user asks for a hub, a vehicle type, a start ("now" or a date and time) and a duration, and the system assigns the vehicle (BR20). **US13** moves vehicles between organizations only; **US04** covers quota usage but none of the §4.1 KPIs.

## 2.6 Use cases

| ID | Use case | Actor | Main flow | Refusals and alternatives |
| --- | --- | --- | --- | --- |
| UC1 | Check availability | End user | Choose hub, type, start and duration; see whether a vehicle of that type is available | No result: clear message and the next free start or another hub |
| UC2 | Book | End user | Give hub, type, start ("now" or a date and time up to 30 days ahead), duration and, optionally, a destination hub; the system checks duration, eligibility, quota and overlap, assigns a vehicle and stores the booking | `QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`; alternative start or hub proposed |
| UC3 | Start use | End user | At the hub, start; the system re-checks the assigned vehicle; booking becomes in progress, vehicle in use, deposit held | Window not open; assigned vehicle late or below minimum battery: swapped for an equivalent one; none left: refused with reason; not started within 15 minutes: booking released |
| UC4 | End use | End user | Warned 5 minutes before the end; end at a hub; vehicle available there; deposit released; overtime added if late | Hub at capacity: 15 extra minutes without overtime and the nearest hub with space is shown; gateway failure leaves ledger pending |
| UC5 | Modify or cancel | End user | Change start or duration within rules, or cancel before start, free of charge | In-progress booking cannot be cancelled |
| UC6 | Report fault | End user | Choose category and note; one ticket; a blocking category (brakes, battery, motor, safety) sends the vehicle to maintenance and its bookings are reassigned; a non-blocking category (cosmetic) only opens a ticket | Duplicate report does not create a second ticket |
| UC7 | Handle ticket | Technician | See assigned tickets by priority; set in progress; resolve | Blocking condition remaining keeps vehicle in maintenance |
| UC8 | Manage hubs and fleet | Operator | Register hubs and vehicles; activate, deactivate, retire; relocate | Vehicle with an active trip cannot be relocated |
| UC9 | Configure rules | Client manager | Set maximum duration, eligibility, hub capacity, department quotas | Quota below current use blocks new bookings only |
| UC10 | View KPIs | Client manager, operator | Open dashboards for business KPIs and technical metrics | Source unavailable is shown as unavailable |
| UC11 | Sign in and administer | All, admin | Register with the organization's e-mail domain or an invitation; OIDC sign-in through the backend (session cookie); admin manages accounts and roles | No valid session or token: 401; wrong role: 403; other domain without invitation: refused |

# 3 Domain model and rules

## 3.1 Conceptual model

Logical model (concepts and attributes, not a database schema). Hubs belong to `organization`; vehicles to `fleet`; bookings and trips to `booking`; tickets to `maintenance`; charges to `billing`; readings to `telemetry` (see [components](../architecture/components.md)). **D**

![Conceptual model](diagrams/domain-model.svg)

Notes: a **Booking** reserves a vehicle for a period and counts against its department's quota; a **Trip** is the actual use between start and end; a **ChargeEntry** belongs to a trip and is billed to the department (ADR 0007, 0009). Users are identified by the OIDC `sub`; credentials live in the identity provider (ADR 0004). A **hub** is a place (for example the Main Building); a **department** is a unit of the organization with a quota; members of many departments use the same hub, and a trip need not go from one hub to another (the destination hub is optional). Everything tenant-owned carries `organization_id` (ADR 0002), protected by an automatic safety net (row-level security or a Hibernate filter, ADR 0016) in addition to explicit filters.

## 3.2 Business rules

"Covered by" names the planned test level; **none has been executed**. Rule IDs are meant to be used as `@BRn` tags in Gherkin and in Xray. Default values are per-organization rules the client can change, except SLA hours (a contract term agreed with the operator, BR16), physical hub capacity (set by the operator, BR11) and the staleness limit (technical, BR5); values tagged **H** are still to be confirmed. Rules BR20 to BR26 and the defaults of BR3, BR4, BR5, BR12, BR13, BR16, BR19 and BR21 were decided by the product owner on 2026-11-24 and 2026-11-25; the reasons are in ADRs 0010 to 0013, except BR2, BR5 and BR19, which are recorded in Appendix B only.

| ID | Rule | Parameters and boundaries | Tag | Covered by (planned) |
| --- | --- | --- | --- | --- |
| BR1 | A vehicle has at most one active booking at any instant | Intervals are half-open and each booking's interval is extended by the turnaround buffer of BR22: end plus buffer equal to the next start is accepted; one minute less is refused with `OVERLAP`. Enforced by an exclusion constraint on `(vehicle_id, tstzrange)`. The buffer does not count toward quota simultaneity (BR2) | D ADR 0003, 0010 | Integration (Testcontainers), concurrency test; Gherkin @BR1 |
| BR2 | Simultaneous bookings of a department never exceed its quota | Quota at most the organization's allocated vehicles (US03). N equals quota: accepted; N plus one: `QUOTA_EXCEEDED`. A quota lowered below current use blocks new bookings and keeps existing ones. Adjacent intervals are not simultaneous | D ADR 0003, US03 | Unit, concurrency integration; @BR2 |
| BR3 | A booking is requested as a start and a duration, and the duration may not exceed the maximum | Start is "now" or a date and time. Maximum per organization rule, default **2 hours**. Equal to the limit: accepted; limit plus one minute: `MAX_DURATION` | E §4.1; D ADR 0010 | Unit; @BR3 |
| BR4 | A vehicle can be used only if it is available, allocated to the user's organization, of an eligible type for the user's department, and its battery is at least the minimum | Minimum battery percent is a per-organization rule, default **20 percent**: 19 refused, 20 accepted. Hubs charge parked vehicles, so the battery is checked at the **start of use** (and at booking only for "now"); a vehicle below the minimum is swapped (BR20). Forecasting battery over future bookings is an extension, not MVP | E §4.1; D ADR 0010 | Unit; @BR4 |
| BR5 | Telemetry older than a staleness limit is shown as unknown, never as a fresh value | Limit is a parameter, default five publish intervals. Stale vehicles are flagged in search | D US07 AC4 | Unit, UI |
| BR6 | A fault of a blocking category makes the vehicle unavailable and opens one ticket per vehicle and unresolved fault; a non-blocking fault opens a ticket without blocking | Blocking: brakes, battery, motor, anything safety-related; non-blocking: cosmetic. Repeated messages or reports create no second ticket; recovered battery does not clear a maintenance restriction (US08 AC5 to AC7). Telemetry checks: silent longer than the staleness limit shows offline; abnormal battery drop or movement without an active trip alerts the operator | D ADR 0006, 0013, US08 | Unit, MQTT integration; @BR6 |
| BR7 | Telemetry processing is idempotent | A message with `observed_at` older than the stored last-seen time is ignored; delivery is at least once | D ADR 0006 | Unit, MQTT integration; @BR7 |
| BR8 | An immediate use is a booking that starts now with a planned end | Planned end is now plus the requested duration, at most the maximum duration (needed because BR1 needs a bounded interval) | D (derived from ADR 0003), ADR 0010 | Unit; @BR8 |
| BR9 | An in-progress booking cannot be cancelled; the user ends the trip instead | | D US11 AC4 | Unit; @BR9 |
| BR10 | A trip ends at a hub | Hub must exist and belong to the organization. A hub at capacity refuses the return and BR24 applies | E §4.1; D ADR 0011 | Unit; @BR10 |
| BR11 | A hub never holds more vehicles than its capacity | Hard limit, never exceeded. The operator sets the physical capacity; the client sets its rule of use within it (§4.1). Enforcement module decided in I3 (audit F12) | E §4.1; D ADR 0011 | Unit; @BR11 |
| BR12 | A deposit is held when the trip starts and released when the trip ends at a hub | Amount per organization, sandbox default **10 EUR**. Held at start, not at booking, because a booking can be up to 30 days ahead. The deposit is captured instead of released when the user does not return the vehicle and the operator closes the trip after recovering it (BR25) | D ADR 0012, 0007, 0009 | Unit with fake gateway; @BR12 |
| BR13 | A trip that ends after planned end plus a grace period incurs an overtime charge per started 15-minute block | Grace per organization rule, default **10 minutes**; sandbox rate **2 EUR per block**. End at exactly planned end plus grace: no charge; one minute later: one block. The charge stops growing when the trip becomes overdue (BR25). The user is warned 5 minutes before the end (bookings longer than 15 minutes), at the end ("return by HH:MM") and every 15 minutes while overtime runs; in the MVP warnings are shown in the app | E §4.1; D ADR 0012 | Unit; @BR13 |
| BR14 | Each charge call carries an idempotency key built from trip and charge kind; the charge is recorded before the gateway is called | A retry or a timeout never produces a second charge | D ADR 0007 | Unit with a gateway that succeeds, fails or times out; @BR14 |
| BR15 | Charges are attributed to the user's department and are not an invoice to the client | No invoice or statement is generated | E §4.3; D ADR 0009 | Unit; review |
| BR16 | A ticket has an SLA deadline set at creation | Deadline equals creation time plus the SLA for its priority. Hours are a client contract term, default **P1 (safety) 4 h, P2 24 h, P3 72 h** | E §4.1; D ADR 0013 | Unit; @BR16 |
| BR17 | Tenant-owned data is read and written only within the caller's organization | Only operator roles may cross organizations. An automatic safety net (row-level security or a Hibernate filter) returns nothing when a filter is forgotten | D ADR 0002, 0016 | Two-tenant repository integration tests, ArchUnit |
| BR18 | A vehicle returns to available only when no blocking condition remains | An open ticket or an active fault keeps it in `Maintenance`; low battery alone keeps it `Available` but not offered (BR4) | D US15 AC2 | Unit; @BR18 |
| BR19 | Moving an employee between departments never deletes bookings | Existing bookings keep counting against the old department until they end; new bookings count against the new one (US02 AC7) | D | Unit; @BR19 |
| BR20 | The system, not the user, chooses the vehicle | PO decision revision 2 (2026-12-16): apply eligibility first; gap >=60 minutes, including no prior reservation, ranks ahead of shorter gaps. Within that group sort by fresh battery descending then gap descending; within the shorter-gap group sort by gap then fresh battery descending. Preserve existing stale/unknown battery handling and deterministic ties. Shared by assignment and reassignment. | D ADR 0010; PO decision revision 2 | Unit/integration; @BR20 |
| BR21 | A booking whose trip has not started 15 minutes after its start is released | No-show timeout per organization rule, default **15 minutes**; the vehicle and the quota slot are freed; no fee is charged | D ADR 0010 | Unit; @BR21 |
| BR22 | Consecutive bookings of a vehicle are separated by a turnaround buffer | Per organization rule, default **10 minutes**; with a booking ending at 10:00, the next may start at 10:10, not 10:09 | D ADR 0010 | Unit; @BR22 |
| BR23 | The hubs can always hold the whole fleet, with a margin | Per organization, using each hub's effective capacity (the client's rule, which never exceeds the operator's physical capacity). Blocking: the sum of effective capacities is at least the number of vehicles allocated to the organization; a capacity change that breaks it is refused. Warning only: A × sum of effective capacities ≥ number of vehicles, with **A = 0.75** by default (about 25 percent free places) | D ADR 0011 | Unit; @BR23 |
| BR24 | A user who cannot return at a full hub gets time to reach another | 15 extra minutes without overtime and the nearest hub with free capacity is shown | D ADR 0011 | Unit; @BR24 |
| BR25 | A trip much later than planned becomes overdue | Overdue when the delay reaches (F − 1) × the booked duration, with F per organization rule, default **2** (a 30-minute booking is overdue 30 minutes after its end). From then on the overtime charge stops growing (the cap), the operator is alerted and a recovery ticket is created for the operator to assign to a technician. The vehicle is never shut down remotely | D ADR 0012 | Unit; @BR25 |
| BR26 | Bookings have a horizon and can be extended | A booking may start at most **30 days** ahead. A trip in progress may be extended if no conflicting booking or quota limit prevents it and the total stays within BR3 | D ADR 0010 | Unit; @BR26 |

## 3.3 Special lifecycles

**Vehicle lifecycle** (assignment §4.1: available, reserved, in use, maintenance, retired). **E**

![Vehicle lifecycle](diagrams/vehicle-lifecycle.svg)

Two modelling choices were decided by the product owner (**D**, [ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md)). First, `Reserved` is entered when a booking window opens, not when a future booking is created; otherwise a vehicle with several future bookings would flip states. Second, "active" is a flag separate from the state: a new vehicle is created inactive, an inactive vehicle is never offered, and deactivating does not move it to `Maintenance`, so time-to-repair and SLA figures only count real faults. Future bookings of a deactivated vehicle are reassigned.

**Booking and trip.**

![Booking lifecycle](diagrams/booking-trip-lifecycle.svg)

**Maintenance ticket** (US14, US15 and N7).

![Ticket lifecycle](diagrams/ticket-lifecycle.svg)

# 4 Architecture notebook

## 4.1 Key requirements and constraints

| Driver | Consequence | Source |
| --- | --- | --- |
| Spring Boot and Java 21; a web UI is required; deployment reachable by the teaching staff | Technology stack and a deployed environment | E baseline rules |
| Three developers, one VM, five weekly iterations | Modular monolith, few containers | D ADR 0001 |
| One deployment serves several client organizations and one operator | Shared schema with `organization_id` | D ADR 0002 |
| No overlapping bookings and no quota overrun, also under concurrent requests | Database-enforced constraints, one transaction | D ADR 0003 |
| Telemetry keeps arriving while users book; simulator is separate and replaceable | Port and MQTT adapter, idempotent processing, latest state kept apart from history | E §4.4; D ADR 0005, 0006 |
| Registration, authentication and roles, but no custom credential code | OIDC with a hosted provider | E §4.1; D ADR 0004 |
| Deposit and overtime in a sandbox; no B2B invoicing | Replaceable gateway port, department ledger | E §4.1, §4.3; D ADR 0007, 0009 |
| Technology-facing metrics in the backoffice | Micrometer, Prometheus | E §4.1; D ADR 0008 |
| Domain code free of framework types; module boundaries tested | ArchUnit rules, `api` packages only | D `AGENTS.md` |
| CI on every push; blocking quality gate; k6 against SLOs | Pipeline and load tests | E §5 (T5, Q2, D2) |

Decided from the audit (2026-11-23): `telemetry` depends on `fleet.api` directly for the latest-state update (F11); the module that enforces hub capacity is chosen in I3 (F12).

## 4.2 Non-functional requirements and SLOs

The objectives below were **agreed by the product owner on 2026-11-25** ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md)) and are **unverified**: none has been measured. Thresholds are recalibrated after the first k6 baseline on representative data. The dataset assumed is 3 organizations, 6 departments, 4 hubs, 60 vehicles and 10 000 historical bookings.

| ID | Objective | Metric and target | Population and load | Verified by |
| --- | --- | --- | --- | --- |
| SLO1 | Booking is fast | p95 latency of `POST /api/v1/bookings` below 500 ms and error rate below 1 percent | 50 concurrent virtual users for 5 minutes, mixed organizations | k6 with thresholds |
| SLO2 | Search is fast | p95 latency of `GET /api/v1/availability` (hub, type, start, duration) below 300 ms *(route confirmed by PO on 2026-12-21; source Google Doc sync owned by PO)* | 50 concurrent users, 60 vehicles, 10 000 bookings | k6 with thresholds |
| SLO3 | Telemetry is processed promptly | p95 lag from `observed_at` to the latest-state update below 5 s | 100 simulated vehicles, 10 messages per second sustained for 5 minutes | Simulator run plus Micrometer timer assertion |
| SLO4 | No double booking and no quota overrun under concurrency | 0 overlapping bookings and 0 quota overruns | 200 concurrent attempts on the last slot of one vehicle and of one department | Integration test with Testcontainers and k6 |
| SLO5 | The dashboard loads quickly | p95 of the user dashboard and KPI endpoints below 800 ms | 25 concurrent users | k6 with thresholds |
| SLO6 | The API stays up during the load window | 99 percent of `/actuator/health` probes succeed during a 30-minute run (a test window, not production uptime) | Continuous probe | k6 or probe script |
| SLO7 | Charges are never duplicated | 0 duplicate ledger entries after 100 forced retries and timeouts | Gateway fake that fails and times out | Integration test |
| SLO8 | A user can book quickly | At most 3 screens from opening the app to a confirmed booking (persona goal of under a minute) | Scripted journey | Playwright E2E counts the screens |

Further non-functional requirements. **Security**: all API endpoints require a valid session (web client, through the backend-for-frontend) or bearer token (machine clients) (ADR 0014), except explicitly public endpoints: health, info, status, OpenAPI documentation and Swagger UI. Public API documentation does not grant access to protected resources or bypass role-based authorization and tenant isolation (ADR 0016 amendment of 2026-11-27, security-policy amendment recorded for PO awareness, not a prior PO approval); HTTPS through nginx on the VM (ADR 0015); tenant isolation per BR17; secrets only through environment variables, never in Git (E §6.2, D `AGENTS.md`). **Maintainability**: ArchUnit rules fail the build on a boundary violation (D ADR 0001). **Portability**: the whole stack starts with Docker Compose (E D3). **Observability**: technical metrics per ADR 0008 (D). **Accessibility**: automated axe checks in the Playwright tests are adopted (valued practice T8, ADR 0017).

## 4.3 Architecture view

**System architecture.** Style: modular monolith with ports and adapters behind a single REST API, plus a separate web client and a separate telemetry simulator. Diagram below is the audited redraw (WW-54); border styles show what exists on `main`. **D**

![System architecture](../architecture/architecture.png)

Technology choices, their roles and the MVP justification are in the [technology rationale](../architecture/technology-rationale.md). Three kinds of data are kept apart: **operational state** (PostgreSQL, tenant-scoped, includes the latest vehicle state that booking reads), **telemetry history** (one row per message, TimescaleDB extension planned) and **application metrics** (Prometheus, no business data).

**Module interaction.** Booking, use and charging:

![Booking, trip and charge sequence](diagrams/seq-booking-trip-charge.svg)

Telemetry ingestion and fault handling:

![Telemetry sequence](diagrams/seq-telemetry.svg)

**External integrations.**

| Integration | Interface and protocol | Adapter and port | How it is tested | Status |
| --- | --- | --- | --- | --- |
| Fleet simulator | MQTT, JSON v1 on `fleet/{vehicle_id}/telemetry`, QoS 1; fault and lock event topics planned | MQTT adapter implementing `TelemetrySource` (D ADR 0006) | In-memory source for domain tests; Mosquitto container for the adapter | Publisher on `main`; adapter missing |
| Payment gateway | In-process call; later HTTPS to a sandbox | `PaymentGateway` port; simulated adapter first, Stripe test mode optional (D ADR 0007) | Fake that succeeds, fails or times out | missing |
| Identity provider | OIDC authorization code run by the backend (backend-for-frontend, session cookie for the browser); bearer JWT for machine clients; JWKS fetched by the backend | Spring Security OAuth2 login and resource server; roles from the groups claim (D ADR 0004, 0014) | `spring-security-test` tokens and sessions; real instance in E2E | resource server in PR #43, not merged; BFF missing |
| Metrics store | HTTP scrape of `/actuator/prometheus`; PromQL over HTTP | Micrometer, `reporting` module (D ADR 0008) | Deployed smoke check | missing |

## 4.4 Deployment view

Only the local Docker Compose file exists. **No VM deployment has been performed or verified**; the table shows the intended container set and what the Compose file on `main` actually contains.

| Container | Image or build | Port (host to container) | In Compose on `main` | Note |
| --- | --- | --- | --- | --- |
| `frontend` | build `./frontend` (nginx) | 127.0.0.1:3000 to 80 | yes | placeholder page |
| `backend` | build `./backend` | 127.0.0.1:8080 | yes | status and health only |
| `db` | `postgres:18-alpine` | 127.0.0.1:5432 | yes | not used by the backend yet; TimescaleDB extension absent |
| `broker` | `eclipse-mosquitto:2` | 127.0.0.1:1883 | yes | anonymous access for local development only; on the VM two least-privilege users, passwords from the environment (ADR 0015) |
| `simulator` | build `./simulator` | none | yes | 3 vehicles, one hub, one message per 10 s per vehicle |
| `authentik-server`, `authentik-worker`, `authentik-db` | `ghcr.io/goauthentik/server:2026.8.5`, `postgres:16.8-alpine` | 127.0.0.1:9000 | no, in PR #43 | identity provider (kept, decided 2026-11-23); on the VM its database moves into the `db` server when the Authentik release supports that PostgreSQL version (ADR 0015) |
| `prometheus` | to be chosen | to be chosen | no | ADR 0008 |
| `grafana` | to be chosen | to be chosen | no | optional, valued practice D6 |
| `proxy` | `nginx` | 443 (public, VM only) | no | only public entry point: HTTPS, web client and `/api` on one origin (ADR 0015) |

![Deployment view](diagrams/deployment.svg)

Environments: no staging or production exists (D5 is a valued practice). On the VM only nginx is public; the certificate source is to be confirmed with the teaching staff (ADR 0015). CD from `main` to the VM (D4) is not implemented, and the blocking SonarQube Cloud gate is configured but only in PR #43, so neither may be claimed as evidence yet. **I** `doc/content/qa/index.md`, `.github/workflows/ci.yml`

## 4.5 Decisions and trade-offs

| Topic | Decision | Alternatives considered | Status |
| --- | --- | --- | --- |
| Style | Modular monolith with eight modules | Microservices (rejected: operations cost, distributed transaction for booking) | D ADR 0001 |
| Tenancy | Shared schema, `organization_id` | Schema or database per tenant | D ADR 0002 |
| Booking consistency | Exclusion constraint plus row lock on the department | Distributed locks, optimistic retries | D ADR 0003 |
| Identity | Authentik with OIDC | Own JWT issuing; Keycloak | D ADR 0004; kept (decided 2026-11-23); VM sizing unverified |
| Telemetry history | PostgreSQL latest state plus history through `TelemetryHistory`; TimescaleDB extension | InfluxDB; plain history table | D ADR 0005; image swapped together with the history writer (decided 2026-11-23) |
| Simulator | MQTT and `TelemetrySource` port | HTTP push to the API | D ADR 0006 |
| Charges | Ledger per department, sandbox gateway | Charge the individual user; B2B invoice | D ADR 0007, 0009 |
| Observability | Micrometer and Prometheus for required metrics; Grafana optional | In-memory metrics; Grafana on the database | D ADR 0008 |
| Booking | User gives hub, type, start and duration; the system assigns and may swap the vehicle | User picks a vehicle from a list | D ADR 0010 |
| Hubs | Capacity is a hard limit with a 25 percent margin warning; full hub gives 15 minutes and the nearest free hub | Soft limit | D ADR 0011 |
| Deposit and overtime | Deposit at trip start; overtime per 15-minute block, capped when overdue | Deposit at booking; per-minute overtime | D ADR 0012 |
| Faults and KPIs | Active flag; blocking and non-blocking faults; latest state in its own table; KPI formulas over active time | Deactivation as maintenance; latest state read from history | D ADR 0013 |
| Web sign-in | Backend-for-frontend with an `HttpOnly` session cookie; registration by domain or invitation | Tokens in the browser (SPA with PKCE) | D ADR 0014 |
| VM deployment | nginx with HTTPS as the only public entry; authenticated broker; one PostgreSQL server | Public ports; anonymous broker | D ADR 0015 |
| API and tenancy | Problem Details errors, OpenAPI from I3, automatic tenant-isolation safety net | Custom error body; explicit filters only | D ADR 0016 |

# 5 API for developers

The API is REST over HTTP and JSON, versioned under `/api/v1`, designed around resources rather than actions, and secured by a session cookie for the web client (backend-for-frontend) or an OIDC bearer token for machine clients, with roles from the groups claim (ADR 0014). Errors use RFC 9457 Problem Details (`application/problem+json`) with a stable `code` property (`QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`, `UNAUTHENTICATED`, `ACCESS_DENIED`) (ADR 0016). The OpenAPI document (`/v3/api-docs`) and Swagger UI (`/swagger-ui.html`) are generated by springdoc from the running backend. They are public and read-only by an explicit exception (`OPENAPI_ENABLED=false` switches them off; internal helper routes such as `/api/v1/demo/*` and `/api/v1/csrf` are hidden) and describe the error body. Availability: they exist on the PR #43 branch (I2 integration) and reach `main` only when that PR is merged; on a running stack they are served at `/v3/api-docs` and `/swagger-ui.html`.

| Resource collection | Purpose | Status |
| --- | --- | --- |
| `/api/v1/status`, `/actuator/health`, `/actuator/info` | Liveness and build information | **I** on `main` |
| `/api/v1/organizations`, `/departments`, `/hubs` | Organizations, quotas and rules, hubs | planned |
| `/api/v1/vehicles` (filters: hub, type, start, duration) | Inventory, availability, lifecycle, latest state | planned |
| `/api/v1/bookings`, `/api/v1/trips` | Booking, start and end of use | planned |
| `/api/v1/tickets` | Maintenance and relocation tickets | planned |
| `/api/v1/charges` | Ledger entries visible to the user and per department | planned |
| `/api/v1/kpis/business`, `/api/v1/kpis/technical` | Backoffice KPIs and technical metrics | planned |

# Appendix A. Coverage of the common MVP core (guidelines §4.1)

| §4.1 requirement | Requirement IDs | Story state | Implemented on `main` |
| --- | --- | --- | --- |
| Find vehicles by hub and type | FR-U1 | partial (US09), N1 | no |
| Book for a period | FR-U2 | covered (US10) | no |
| Start an immediate use | FR-U3 | partial (US10), N2 | no |
| End the use at a hub | FR-U4 | **missing**, N2 | no |
| User dashboard with uses and charges | FR-U6 | **missing**, N3 | no |
| Register vehicles | FR-O1 | covered (US05) | no |
| Register hubs | FR-O2 | **missing**, N1 | no |
| Vehicle lifecycle with activate and deactivate | FR-O3 | partial (US06), N8 | no |
| Tickets with SLA deadline, assigned to technician | FR-O4 | partial (US08, US12, US13), N7 | no |
| Operator dashboard: fleet status and open tickets | FR-O5 | partial (US06), N6 | no |
| Client rules of use | FR-C1 | partial (US03), N9 | no |
| Business KPIs | FR-C4 | partial (US04), N6 | no |
| Technology metrics | FR-C5 | **missing**, N6 | no |
| Registration and authentication | FR-M1 | **missing**, N5 | PR #43, not merged |
| Role-based access including admin | FR-M2 | partial (US02), N5 | PR #43, not merged |
| Deposit and overtime charge | FR-P1, FR-P2 | **missing**, N4 | no |
| Consume the simulator; reflect it in state | FR-T1, FR-T2 | partial (US08) | publisher only |

# Appendix B. Product-owner decisions and remaining open points

Decided on 2026-11-23 (architecture audit, PR #37), 2026-11-24 (review of this document, PR #38) and 2026-11-25. The reasons are recorded in ADRs 0010 to 0017:

1. ADR 0008 and ADR 0009 are accepted.
2. Parameters: lowering a quota keeps existing bookings (BR2); maximum duration 2 hours, minimum battery 20 percent, staleness limit five publish intervals, overtime grace 10 minutes charged per 15-minute block, SLA P1 4 h / P2 24 h / P3 72 h, no-show 15 minutes, turnaround buffer 10 minutes, booking horizon 30 days, minimum future-booking lead 5 minutes (fixed PO decision, 2026-12-16), overdue factor 2, hub margin A = 0.75. They are per-organization rules with these defaults, except the SLA hours (contract term) and the staleness limit (technical).
3. Booking: the user gives hub, type, start and duration; the system assigns the vehicle and may swap it before the start (BR20). Hubs charge parked vehicles; battery is checked at the start of use (BR4).
4. Hub capacity is a hard limit (BR11, BR23); a full hub gives 15 extra minutes and points to the nearest hub with space (BR24). The enforcing module is chosen in I3 (audit F12).
5. Deposit held at the start of the trip, released at the end, captured when the operator closes the trip after recovering an unreturned vehicle (BR12, confirmed 2026-11-25); overtime and the overdue state per BR13 and BR25. Sandbox values: deposit 10 EUR, overtime 2 EUR per 15-minute block. The user dashboard always shows charges, minimally: "no charge" for a normal trip, deposit hold and release not as two lines, overtime on its trip labelled "billed to department" (N3).
6. `telemetry` depends on `fleet.api` directly (audit F11).
7. Quota transfer on a department change per BR19.
8. Lifecycle: `Reserved` when the booking window opens; "active" is a separate flag and new vehicles start inactive (section 3.3).
9. The Compose database image is swapped to TimescaleDB together with the history writer; Authentik stays.
10. Faults: blocking and non-blocking categories; simple telemetry checks (offline, abnormal battery drop, movement without a trip); latest state stays in its own table; KPI formulas over active time (ADR 0013).
11. Web sign-in through a backend-for-frontend; registration by organization e-mail domain or invitation; separate roles (ADR 0014).
12. VM: nginx with HTTPS as the only public entry; Mosquitto users `ww-telemetry-pub` and `ww-telemetry-sub` with random passwords kept out of Git; one PostgreSQL server (ADR 0015).
13. API: Problem Details errors, OpenAPI from I3, automatic tenant-isolation safety net (ADR 0016).
14. Extensions are planned after the MVP core; the roadmap is a forecast and stays as written; SLOs are agreed with SLO2 at 300 ms and SLO8 in screens; axe accessibility checks are adopted (ADR 0017).

Still open:

- Create draft stories N1 to N9 (and the rules BR20 to BR26) in Jira and place them in I3 or I4.
- Update US05, US09, US10 and US12 in Jira to the decisions above.
- Link this PDF from Jira.
- Certificate source for the VM, once the VM and its domain are known (ADR 0015).

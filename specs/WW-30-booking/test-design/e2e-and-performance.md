> Status: Draft / Pending independent approval. Independent test design, 2026-12-13. Designed, not executed, not approved. Covers SLO8 (Playwright + axe), SLO1 (k6) and the SLO4 post-run integrity check. Scenarios: [features/slo-journey-and-load.feature](features/slo-journey-and-load.feature).

# WW-30: Playwright journey with axe, and the k6 SLO1 scenario

Official basis: Product Spec Table 4.2 and the measurement note (SLO1, SLO4, SLO8), ADR 0017, QA Manual §3.4 and T8 (WCAG 2.2 AA target; release criterion "no unresolved critical or serious axe finding and applicable manual checks pass"; "absence of a report is not evidence of accessibility"), §5.3-5.4 (isolated seeded builds, retain reports/traces/screenshots with exact SHA; an aborted, empty or invalid run cannot prove compliance; "missing functionality is NOT RUN/MISSING"). Existing conventions: Playwright project under `app/e2e/` (`playwright.config.ts`, tests in `tests/`, helpers `support/app.ts`, personas `support/env.ts`), k6 under `app/load/` (`k6-booking-flow.js` is **prepared, not executed**).

## 1. Playwright journey: at most 3 screens (SLO8)

### 1.1 What counts as a screen (the counting rule, fixed before implementation)

SLO8 says "at most 3 screens from opening the app to a confirmed booking" and "counts screens, not machine execution seconds". The test counts **distinct views**, recorded by a small helper in the Playwright test (not by the application):

* a view is the pair (URL path without query, text of the level-1 heading or the accessible name of the main landmark);
* a modal dialog (`role="dialog"` that takes focus) is a separate view;
* a route change that keeps the same pair, an in-place update (live availability, an inline validation message, a refusal banner) and a page reload are **not** new views;
* the count runs from the **first authenticated application view** (a session is established by the test's `signInAs` helper) to the first view that shows the confirmation (a heading or `role="status"` naming "confirmed", with the hub, the vehicle, start and end of the booking just created).

The identity-provider sign-in views are **not** part of the budget in SCN_NF_01; SCN_NF_02 records the cold-start count including them as information, because the Product Spec does not say whether "opening the app" includes sign-in (finding F-16). The expected shape from `spec.md` FR-020 is: home, booking form with live availability, confirmation (3).

### 1.2 Scenarios and data

| Id | Journey | Data | Assertions |
|---|---|---|---|
| J1 (SCN_NF_01) | Marta (EMPLOYEE, Rehabilitation, Hospital da Ria) opens the app with a session, chooses hub "Outpatient Clinic", type e-bike, tomorrow 14:00, 60 minutes, submits | two active e-bikes at the hub, quota free | screens <= 3; confirmation shows hub, vehicle, start/end in the user's display format and the same instants as the API; the booking appears once in "my bookings"; a database/API read confirms one committed booking; no console errors |
| J2 | Same, refusal then alternative | all e-bikes booked until 15:00, one free at "Main Building" | refusal shown on the form (not a new screen); the proposed alternative is applied in **one action**; the next submission confirms; screens still <= 3 |
| J3 | Quota refusal | department at quota | refusal explains the quota and offers the next start; no booking created |
| J4 | Validation | 121 minutes; start in the past; start 31 days ahead | field-level messages, focus moved to the first invalid field, nothing stored |
| J5 | Cross-tenant (UI) | URL of the other organization's booking or hub typed by hand | the app shows a "not found" view identical to an unknown id and no data of the other organization |
| J6 | Keyboard only | J1 with only keyboard | all controls reachable, visible focus, Enter submits, result announced |

The seeded build is isolated and the data synthetic (WW-77 dataset). The clock is controlled through the environment's test clock if it has one; otherwise "tomorrow" is computed in the test from the server date and the instants are compared as instants.

### 1.3 axe scan

* Library: `@axe-core/playwright`; tags `wcag2a`, `wcag2aa`, `wcag21a`, `wcag21aa`, `wcag22aa`; scanned at each **state** (SCN_NF_03 table): home, empty form, validation error, live availability, refusal with alternative, confirmation, my bookings (with data and empty), and a dialog if one is used.
* Gate: **0 violations of impact `critical` or `serious`** (QA Manual release criterion). `moderate` and `minor` are listed with rule id, selector and a screenshot. The stricter "0 violations" of `spec.md` FR-020 is recorded as a target and as a finding (F-15): the Manual and the spec disagree on strictness.
* Each scan stores the JSON result as an artifact with the SHA and the state name. A scan of a state that was not reached is **missing**, not passed.
* Manual checks recorded (axe finds only part of the problems): keyboard path (J6), 400 % zoom reflow, colour contrast of error text, screen-reader names for hub, type, start and duration, focus management after a refusal, error text association (`aria-describedby`).
* Negative control: a deliberately broken fixture page (an image without alternative text, a button without name) must be reported by the same helper, proving the scan can fail (QA Manual §5.4 "accessibility: detect the seeded issue").

## 2. k6 SLO1 scenario

SLO1: p95 latency of `POST /api/v1/bookings` below 500 ms and error rate below 1 %, 50 concurrent virtual users for 5 minutes, mixed organizations. The existing `k6-booking-flow.js` already encodes 50 VUs and 5 min and aborts when the target lacks the endpoints; this design fixes what the **workload and the counting** must be.

### 2.1 Environment and data

* Isolated staging-like environment (WW-84), real PostgreSQL, the application in its production configuration (production role, row-level security on). Record the build SHA, environment, seed counts per organization, tenant distribution, k6 and tool versions, workload, duration, request counts and raw outputs.
* Seed (synthetic): at least 3 organizations (the existing synthetic dataset has 3 organizations, 6 departments, 4 hubs); at each organization at least 20 active vehicles per type at the hubs and departments with quotas large enough that quota is **not** exhausted in 5 minutes by valid traffic (so the measurement is latency, not refusals). Each VU has its own employee token (a token per organization is not enough: 50 VUs must be 50 subjects or a stated mapping).
* Type values: the existing script defaults to `e-bike`; the fleet contract uses `ELECTRIC_BIKE` and `CARGO_BIKE` (F-10). The script must read the type per organization from the seed.

### 2.2 Workload mix (per iteration, with 1 s think time)

| Share | Request | Intended outcome (the check) |
|---|---|---|
| 85 % | valid booking in the VU's own time lane (a distinct window per VU and iteration so valid requests do not conflict with each other), within the horizon, 30-120 min | 201 |
| 5 % | request that conflicts with an earlier booking of the same VU | 409 (`OVERLAP` or `VEHICLE_UNAVAILABLE`) |
| 4 % | duration 121 | refusal `MAX_DURATION` |
| 3 % | start beyond the horizon | 422 `VALIDATION_FAILED` |
| 3 % | hub of another organization | 404 `HUB_NOT_FOUND` |

Each request carries a tag `intended` so the thresholds can use it. A response is an **expected refusal** when its status and `code` equal the intended outcome; **anything else is a technical error**: 5xx, a timeout, a connection error, 401/403, and a 2xx/4xx that differs from the intended outcome (for example a 201 for the over-maximum request, which is a correctness error, not a latency datum). The error-rate denominator is all booking requests after warm-up.

### 2.3 Thresholds (k6)

* `http_req_duration{name:book}`: `p(95)<500` (`abortOnFail` false) measured after a **30 s warm-up** (the warm-up samples are tagged and excluded; their count is reported). Latency is computed over all intended outcomes of POST (valid and refused), as SLO1 names the endpoint, and also reported separately for 201 only.
* `booking_technical_errors`: a k6 `Rate` counting technical errors over booking requests: `rate<0.01`.
* `http_reqs{name:book}`: `count>0` and a minimum count (50 VUs for 5 minutes at 1 s think time should produce thousands), so a latency threshold cannot pass vacuously.
* `checks`: `rate>0.99` on the intended-outcome check.
* The run is **NOT RUN** (never PASS) if: the setup probe finds no booking endpoint, fewer than 3 organization tokens, no hubs for a token, zero booking samples, an aborted run (non-zero exit with `abort`), or the environment was not the recorded one.
* After the run: the SLO4 integrity check CS1/CS2/CS3 (concurrency-and-isolation.md §3) over the committed data; a latency pass with an overlap in the data is a **failure**.

### 2.4 Related, separate runs

* SLO4 itself is the 200-attempt integration test (ac5-concurrency.feature); a k6 contention scenario (200 VUs, one vehicle) may be run as a second evidence source ("Integration test with Testcontainers **and k6**", Product Spec).
* A mixed soak of 15 minutes with 5 % cross-tenant probes is optional evidence for AC8 under load (I9).

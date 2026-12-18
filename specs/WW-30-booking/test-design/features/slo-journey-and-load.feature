# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30
Feature: Booking is fast and quick to reach: SLO1 (latency, errors), SLO4 (invariants under load), SLO8 (at most 3 screens, accessible)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Product Spec Table 4.2 (SLO1: p95 of POST /api/v1/bookings below 500 ms and error rate below 1 percent, 50 concurrent
  # virtual users for 5 minutes, mixed organizations, k6 with thresholds; SLO4; SLO8: at most 3 screens from opening the app to a confirmed
  # booking, Playwright E2E counts the screens, "SLO8 counts screens, not machine execution seconds"), measurement note ("distinguish
  # expected refusal from technical failure; warm-up and error-rate denominator; record SHA, environment, seed counts, tenant
  # distribution"), ADR 0017 (axe accessibility checks adopted), QA Manual T8 and §3.4 (WCAG 2.2 AA target; release criterion: no
  # unresolved critical or serious axe finding and applicable manual checks), §5.4 (a missing or aborted run is NOT RUN, never a pass).
  # The k6 run against staging belongs to WW-84; these scenarios define WHAT is measured. Designs: e2e-and-performance.md.
  # No Xray Test exists for SLO1 or SLO8: TBD-new Tests are proposed (README).

  @TEST_TBD-new-WW-30-3 @SLO8 @SCN_NF_01 @e2e @critical
  Scenario: An employee reaches a confirmed booking in at most 3 screens
    Given the synthetic organization "Hospital da Ria" with hub "Outpatient Clinic" holding two active e-bikes
    And employee "marta" has a valid session and opens the application
    When she books an e-bike at "Outpatient Clinic" starting tomorrow 14:00 for 60 minutes using only the visible controls
    Then the page shows a confirmed booking with its hub, vehicle, start and end
    And the number of distinct screens visited from the first authenticated screen to the confirmation is at most 3
    And the booking exists once in my bookings
    # Counting rule (README of e2e-and-performance.md): a screen is a distinct (route path, level-1 heading) pair or a modal dialog that
    # takes focus; reloads and in-place updates of the same screen count once. The Authentik sign-in page is counted separately
    # (SCN_NF_02) because SLO8 says "opening the app".

  @TEST_TBD-new-WW-30-3 @SLO8 @SCN_NF_02 @e2e @pending_po
  Scenario: Cold start including sign-in is reported but not part of the SLO unless the PO says so
    # SLO8 "from opening the app to a confirmed booking" may include the identity-provider screens. ALT: count them; the budget of 3
    # would then be impossible with the current sign-in flow (two or more provider screens). The test records the number, no assertion.
    Given employee "marta" is signed out
    When she opens the application and signs in and books as in SCN_NF_01
    Then the total number of screens including the identity-provider screens is recorded in the report

  @TEST_TBD-new-WW-30-3 @SLO8 @SCN_NF_03 @e2e @a11y @critical
  Scenario Outline: The screens of the booking journey have no unresolved critical or serious accessibility finding
    Given employee "marta" has a valid session
    When she reaches the state "<state>" of the booking journey
    And an axe scan runs with the tags "wcag2a, wcag2aa, wcag21a, wcag21aa, wcag22aa"
    Then there is no violation of impact "critical" or "serious"
    And every violation of impact "moderate" or "minor" is listed in the report with its rule id and selector

    Examples:
      | state                                              |
      | home with the booking entry point                  |
      | empty booking form                                 |
      | booking form with a validation error               |
      | booking form with live availability shown          |
      | booking form after a refusal with an alternative   |
      | confirmation of a booking                          |
      | my bookings list                                   |
      | my bookings list when empty                        |
    # spec.md FR-020 asks for 0 violations of any impact; the QA Manual release criterion is "no critical or serious". The stricter one is
    # recorded as a target, the Manual's as the gate (finding F-15).

  @TEST_TBD-new-WW-30-3 @SLO8 @SCN_NF_04 @e2e @a11y
  Scenario: The whole journey and a refusal can be completed with the keyboard alone and are announced to assistive technology
    Given employee "marta" has a valid session and a hub whose vehicles are all booked at the chosen time
    When she completes the form using only Tab, Shift+Tab, arrow keys, Enter and Space
    Then every control is reachable in a logical order and shows a visible focus indicator
    And the refusal appears in a live region or an alert and receives focus or is announced
    And the proposed alternative can be applied with one action and the next submission confirms
    And the manual checks "400 % zoom reflow, colour contrast of error text, screen-reader labels for hub, type, start and duration" are recorded as done or not done

  @TEST_TBD-new-WW-30-2 @SLO1 @SCN_NF_05 @perf
  Scenario: SLO1 workload against a staging-like environment
    Given the environment, build SHA, seed counts per organization and tenant distribution are recorded
    And at least 3 seeded organizations each with its own bearer token, hubs, departments with quota, and vehicles in numbers that cannot be exhausted in 5 minutes
    When 50 virtual users run for 5 minutes after a warm-up of 30 seconds, each posting bookings with a mixed workload of 85 % valid, 5 % conflicting, 4 % over the maximum duration, 3 % beyond the horizon, 3 % for a hub of another organization
    Then the p95 of "POST /api/v1/bookings" is below 500 ms
    And the technical-error rate is below 1 percent, where an expected refusal (409 or 422 or 404 matching the request's intended outcome) is NOT an error
    And the number of requests, the denominator of the rate and the count of each outcome are reported
    And a request whose response status does not match its intended outcome counts as a technical error
    And a run that is aborted, empty, has zero booking samples, or targets an environment without the endpoint is reported as NOT RUN and never as a pass

  @TEST_TBD-new-WW-30-2 @SLO4 @SCN_NF_06 @perf @critical
  Scenario: After the load run the committed data is still correct (SLO4 on real data)
    Given the SLO1 run of SCN_NF_05 has finished
    When the committed bookings are checked with the committed-state checks CS1, CS2 and CS3
    Then there are 0 overlapping bookings (buffer included) and 0 quota overruns
    And the number of "201" responses equals the number of new committed bookings
    And no booking exists for a vehicle of another organization than the booking's

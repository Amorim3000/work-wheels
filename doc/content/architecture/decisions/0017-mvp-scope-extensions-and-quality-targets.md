# 0017. MVP scope, extensions and quality targets

**Status:** Accepted · 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md)).

**Context.** The specification listed the valued extensions as "not committed", mapped epics to iterations, and proposed SLOs that were not yet agreed (WW-57). The product owner reviewed these points.

**Decision.**
- **Extensions** (observability dashboards, GBFS feed, geofencing, notifications, maps, photos) are **planned after the MVP core**; the order is not fixed. The common MVP core (§4.1) is finished first.
- The **roadmap** in the specification is a forecast and stays as written; if I3 finishes early, I4 work is pulled forward.
- Moving vehicles between client organizations (FR-O7) has the lowest priority among the team's own requirements.
- **SLOs are agreed** with two changes: SLO2 (search and availability) p95 below **300 ms**, because it is a read and must be faster than booking; SLO8 is measured as **at most 3 screens** from opening the app to a confirmed booking, checked in the E2E test, because Playwright measures the machine, not a person.
- **Automated accessibility checks** (axe in the Playwright tests) are adopted (valued practice T8).

**Consequences.**
- The QA manual and the SLO page record the SLOs as agreed and T8 as adopted.
- k6 thresholds use 300 ms for search.

**Rejected.**
- Moving start and end of use from I4 into I3: the product owner expects a heavy I3 for the team.
- Measuring SLO8 in seconds with Playwright.

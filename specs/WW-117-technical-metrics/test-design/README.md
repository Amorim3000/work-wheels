# WW-117 test design (independent agent, 2026-12-11)

These tests were designed from the requirements by an agent that did not write the spec, before any implementation exists. Nothing here has run, and nothing is approved. No requirement was changed; anything unclear is listed under findings below.

| File | What it holds |
| --- | --- |
| [WW-117.feature](WW-117.feature) | 34 Gherkin scenarios (76 after outline expansion): AC1 7, AC2 9, AC3 3, AC4 7, AC5 3, proposed AC6 2, FR-015 3 |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 10 timing and concurrency cases (C-117-01..10), 8 isolation cases (I-117-01..08), 9 UI/E2E checks (E-117-01..09) |
| [../traceability.md](../traceability.md) | Section "Test design 2026-12-11": AC → scenarios → proposed Xray Test |

The feature file was parsed with the official Gherkin parser (`io.cucumber:gherkin` 42.0.1). It has no parse errors, and every pickle has exactly one `@TEST_` and one `@REQ_` tag.

## How Prometheus is stubbed

Cucumber and integration tests replace Prometheus with WireMock, never a real instance (RQ8). The feature header names seven readings, one per query in `contracts/metrics-source-port.md`. A scenario sets the result of each reading, or makes it fail: connection refused, HTTP 500/503, `status:"error"`, an unparsable body, or a delay past or just inside the 500 ms budget. The results include `empty`, `NaN`, `±Inf`, negative values and ratios above 1. A shared step ("answers every reading with enough samples and coverage") sets valid defaults: p95 0.2 s, 1000 requests, ratio 0.01, lag 1 s with 1000 messages, coverage 1. Each scenario then overrides only what it tests.

WireMock proves only the HTTP behaviour and the mapping to states. The PromQL itself is proved by promtool on deterministic series, together with a golden-string unit test that shares its inputs (C-117-09, I-117-03). The full chain (synthetic load → series → PromQL → API → panel) can only be shown by the deployed comparison in `quickstart.md`. That is manual evidence for AC3, not a Cucumber result.

## Tags

- `@REQ_WW-117` on the feature. On each scenario: `@TEST_pending` and `@AC1`..`@AC5`, `@AC6` for the proposed criterion, or `@FR-015` for `platformHealth`, which has no Jira AC.
- `@pending_po` marks scenarios that depend on XD-18, which is still open. These scenarios assert the **official** rule: ADR 0008 and AC5 as written say metrics carry no tenant data, which means no per-organization scope. The proposal's oracle is written as Gherkin in a comment above each scenario. Only one scenario holds under both outcomes: a client manager naming another organization's `clientId` gets the same 404 as for an unknown one (XD-14).
- When the scenarios move under `app/`, add `@wip` until the story is implemented.

## Derivation sources

- `spec.md` (Jira AC1–AC5 as quoted, proposed AC6, FR-001..FR-016, edge cases, SC-001..SC-007, RQ1..RQ11), `contracts/technical-metrics-api.md` (shape, states, codes, UI words), `contracts/metrics-source-port.md` (meters, queries, adapter rules, configuration), `data-model.md` (availability policy and order of states), `test-strategy.md` (boundaries 99/100 and 0.89/0.90, followed and extended), `traceability.md`.
- Register: XD-14, XD-16, XD-18 (including the story-level item "Fleet Manager yes, ADMIN no"); the PR #105 answer on BR5 freshness; the PR #107 `clientId` convention; the PR #108 UI conventions.
- ADR 0008, ADR 0014, ADR 0016. Product baseline: BR5, SLO3 (lag), SLO5 (800 ms).
- WW-86 `contracts/admin-accounts.md` (consumer of `platformHealth` and the panel).

### Unit oracle for FR-016 (BR5 freshness policy in `telemetry.api`)

This is not Gherkin, because the policy is in-process. Inputs: publish interval 10 s, so the limit is 5 × 10 = 50 s (BR5). "Age = the worse of the two clocks" is read as `max(now − observedAt, now − receivedAt)`; that reading is part of F-117-05 below.

| now | observedAt | receivedAt | age | stale? |
| --- | --- | --- | --- | --- |
| 10:00:40 | 10:00:00 | 10:00:02 | 40 s | no |
| 10:00:50 | 10:00:00 | 10:00:02 | 50 s | open: is the limit inclusive? (F-117-05) |
| 10:00:51 | 10:00:00 | 10:00:50 | 51 s | yes; last value and age still returned |
| 10:00:51 | 10:00:49 | 10:00:00 | 51 s | yes (received clock is the worse one) |
| 10:00:00 | 10:03:00 (future, accepted up to 5 min) | 10:00:00 | open (F-117-05) | open |

## Findings (ambiguous, contradictory or not testable as written)

| Id | Where | Finding | How the design handles it |
| --- | --- | --- | --- |
| F-117-01 | `spec.md:98` (FR-012, AC5) vs `spec.md:96` (FR-010) | **Contradiction, already declared (XD-18).** AC5 as written forbids tenant data in labels; the per-organization design needs it. | The AC5 tenant scenario, the CM-scope scenarios and AC6 are `@pending_po`, written against AC5 as written with the proposal in comments. The personal-data scenario holds under both outcomes and is not pending. |
| F-117-02 | `data-model.md:30` vs `contracts/technical-metrics-api.md:61,63` | **Inconsistent.** The data model says `SOURCE_UNAVAILABLE` carries "unit only". The contract says `sampleCount` and `coverage` are `null` "when the source did not answer", which suggests they are present when the source answered with an invalid value (NaN with 500 samples). | For an invalid value the scenarios assert only `status` and `value: null`. For an unreachable source they assert all three are null. Open question below. |
| F-117-03 | `spec.md:55`, `spec.md:96`, `contracts/technical-metrics-api.md:20` vs `contracts/metrics-source-port.md:17` | **Ambiguous.** "Does not resolve to exactly one organization" cannot mean two organizations for the `CLIENT_MANAGER` role, because the membership key `(subject, role)` allows only one client-manager row. The only reachable case is a client-manager row with no organization. Scope resolution looks at the client-manager row alone, while meter attribution looks at `CLIENT_MANAGER` and `EMPLOYEE` rows together ("ambiguous" → `none`). The two rules can disagree for a fixture that breaks DEC-21 (client manager in A, employee in B). | Only the null-organization case is tested (403). Open question below. |
| F-117-04 | `contracts/metrics-source-port.md:44,52` | The rendering of `{A}` = `job="backend", {scope}` with an empty scope is not exact: is there a trailing comma, and are spaces allowed? The golden strings must match promtool character for character. | The Cucumber scenario checks the queries against the documented expressions; the exact text is left to the golden-string unit test, written from the promtool file. |
| F-117-05 | `spec.md:102` (FR-016) | **Ambiguous.** It is unclear whether "age as the worse of the two clocks" means the larger of the two ages, whether the limit is inclusive, and what happens to an `observed_at` in the future (accepted up to 5 min). Which "publish interval" sets the limit (per vehicle, or the global parameter)? | Unit oracle table above, with the open rows marked. |
| F-117-06 | `review-questions.md:74,91,108` vs `spec.md:92` | **Provenance inconsistency.** The spec labels the 100-sample minimum, the 5xx-only error rate and the aggregated p95 as "Reviewer decision", but `review-questions.md` says "Decided by reviewer, pending PO approval". | Tested as written; the thresholds are read from configuration, so a PO change alters data, not the tests. |
| F-117-07 | `contracts/technical-metrics-api.md:16` vs the register's story-level item for WW-117 FR-011 | Until XD-18 is decided, a fleet manager or admin sending `clientId` gets `422`. The register recommends "Fleet Manager yes, ADMIN no", and nothing says whether a refused admin would then get 422 or 403. | `@pending_po` outline asserts the interim 422; the comment lists both proposed oracles. |
| F-117-08 | `contracts/technical-metrics-api.md:52` | "No answer within the request budget" → `UNKNOWN`, but which budget is meant: the 500 ms Prometheus budget or the 800 ms endpoint target? | C-117-10 and the FR-015 outline use "does not answer within the budget"; the number must be set before implementation. |
| F-117-09 | `spec.md:121` (SC-007) | Endpoint p95 < 800 ms has no workload (users, rate, duration); SLO5 uses 25 concurrent users for dashboards. | Measured in C-117-01 and recorded, not used as a gate (as RQ9 says: "subject to measurement"). |
| F-117-10 | `spec.md:80` | "The panel's own requests appear in the figures of the caller's scope." Under XD-18 rejected, they appear in the platform figures. | I-117-07 covers both. |
| F-117-11 | `app/e2e/package.json` | No axe dependency in the E2E project. | E-117-07 assumes `@axe-core/playwright` is added. |
| F-117-12 | `spec.md:31` (AC3) | AC3 "matches the Prometheus query" cannot be shown end to end in CI, because there is no Prometheus in E2E (RQ8). | Split: promtool (PromQL values), WireMock Cucumber (values pass through unchanged), deployed comparison (manual evidence in Xray). |

## Genuine open questions

1. Does `SOURCE_UNAVAILABLE` for an invalid value carry `sampleCount` and `coverage`, or null (F-117-02)?
2. Should scope resolution and meter attribution share one rule for "exactly one organization" (F-117-03)?
3. FR-016: the inclusive limit, future `observed_at`, and which publish interval (F-117-05)?
4. Which budget makes `platformHealth` `UNKNOWN` (F-117-08)?
5. What would a refused admin `clientId` get after XD-18: 422 or 403 (F-117-07)?

## What waits for dependencies

| Dependency | Tests that wait |
| --- | --- |
| PO and team: XD-18 (ADR 0008 amendment, AC5 rewording, AC6) | the `@pending_po` oracles switch to the proposal if accepted: C-117-05 per-organization part, C-117-06, I-117-03 |
| WW-26 `reporting` module (PR #107) | everything server-side: WW-117 is stacked on it |
| WW-22 shared `MembershipPolicy` (integration order WW-22 first) | scope resolution scenarios of AC4 |
| Fleet owner: nullable `organizationId` on `VehicleRef` | lag attribution (C-117-06), the tenant part of the label scan |
| promtool CI target and `app/monitoring/technical-metrics.test.yml` | AC3 PromQL proof |
| PR #108 conventions and axe | E-117-06..09 |
| WW-86 | the admin-area placement of the panel and its E2E (owned by WW-86) |

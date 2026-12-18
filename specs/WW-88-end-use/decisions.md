# WW-88 implementation decisions and authorization

Afonso Amorim, acting as Product Owner and responsible for WW-87 and WW-88, explicitly authorized integral implementation in this session on 2026-12-16, incorporating the decisions already published. This is implementation authorization only; it is not independent QA approval, human code review, Xray execution, or acceptance sign-off.

Sources: [PO decisions on PR #126](https://github.com/Amorim3000/work-wheels/pull/126#issuecomment-7697322971), [follow-up on D-04](https://github.com/Amorim3000/work-wheels/pull/126#issuecomment-7698129091), [PR #80 follow-up](https://github.com/Amorim3000/work-wheels/pull/80#issuecomment-7698128496), and [decisions on PR #115](https://github.com/Amorim3000/work-wheels/pull/115). Incorporated rules: keep the overdue cap and permit only one extension per trip; at a second full hub, show the nearest hub with space and do not grant another extension; full-hub extension does not move an already-frozen overdue threshold/charge; allow an already overdue trip to be returned and release its deposit, while WW-118 owns recovery closure/capture; no overtime accrues after a reported fault and at least one minute stationary at the same GPS position, with deposit release on operator closure and future booking reassignment when the fault is known; any blocking fault code without a ticket blocks return; retain D-07's guaranteed-place rule and show a clear message on a momentarily stale read; malformed `hubId` is 422 `VALIDATION_FAILED`, well-formed unknown id is 404; retain the recorded P-2b reading and accept the one-time extension risk up to 15 minutes. Keep the existing code contracts and update Table 4.4 in the story-owned artefacts.

PR #126 also resolves: reject XD-05 exceptional capacity; exclude recovered trips from usage (XD-19, PR #115); use the planned end for the first warning and grace end for the final `return by` warning (Q88-1); accept an overdue return and release its deposit (Q88-3); treat a blocking telemetry code as a blocker even before ticket creation (Q88-5); accept the bounded one-time extension risk (Q88-11); and keep the overdue cap/one-extension rule (PR #80 Q2/Q3). The decisions register and feature/test artifacts reflect these answers.

## Decisions confirmed for this implementation continuation

- **XD-22 (PR #115):** early return shrinks counted quota only: `quota_end := min(quota_end, actual_end)`. `blocked_until` is unchanged. The shared booking predicate continues to count `[start_at, quota_end)`.
- **T043 / PO-24-2 (PR #115):** split each trip's utilization duration across every reporting period it overlaps. Count a completed trip exactly once, in the period where `from <= actual_end < to`; all reporting intervals are `[from,to)`.

These are published PO decisions in PR #115, reaffirmed by the user for the 2026-12-17 continuation. They replace older pending/contradictory notes in the story artefacts; they do not imply independent QA approval.

These decisions are product input, not independent QA oracle approval. Any remaining QA/Xray/review gates are reported as pending unless actually completed.

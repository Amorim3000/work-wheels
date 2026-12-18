> Status: QA design approval reported by the PO. Designed, not executed. The rules are derived from the Product Specification (BR1-BR4, BR17, BR26, UC2), Jira WW-113 and ADR 0016, never from an implementation.

# Expected-outcome rule for the PICT cases

The rule is a total function from one generated row to an **allowed outcome set**. It is written so that any correct implementation satisfies it. Where the official sources do not fix the order of several faults, the rule allows every code that applies and nothing else.

## Fixture that a row stands for

One department with quota 5 (`Quota=below`: 0 held; `at`: 5 held on other vehicles in the window, other vehicles exist). Hub of the request: own hub, or a hub of another organization (`HubOwner=foreign`). Vehicle V1 at the requested hub with the given type, activity, state, allocation, battery (fresh reading observed 1 minute before the fixed clock; `unknown` = no reading) and a time situation (`blocked` = an existing booking of another department overlaps the request window on V1 and on V2). `SecondVehicle=healthy` adds V2: same type and hub, own organization, active, `AVAILABLE`, battery 80 fresh. `Start`: `now`, `future` (tomorrow), `horizon_limit` (exactly clock + 30 days), `beyond_horizon` (+1 s), `past` (clock - 1 s). `Duration`: 60, 120, 121 minutes.

## Step 1 - request faults (independent of resources)

| Fault | Condition | Code (status) |
|---|---|---|
| R1 | `Start` in {`past`, `beyond_horizon`} | `VALIDATION_FAILED` on `start` (422) [PO-approved RQ-16] |
| R2 | `Duration = over_max` | HTTP 422 `MAX_DURATION` [PO-approved RQ-02, PR #123 comment #7744042452] |
| R3 | `HubOwner = foreign` | `HUB_NOT_FOUND` (404) |

## Step 2 - resource faults (only meaningful when R1-R3 are absent)

* `usable_non_time(v)` = vehicle is own-organization, active, state `AVAILABLE`, and (`Start != now` or battery in {`at_min`, `high`}). Vehicle type in this model matches `RequestedType`; department-level type eligibility is out of MVP.
* `U` = set of vehicles with `usable_non_time`.
* `Q` fault: `Quota = at` -> `QUOTA_EXCEEDED`.
* `V` fault: `U` empty -> `VEHICLE_UNAVAILABLE`.
* `T` fault: `U` not empty and `TimeFree = blocked` -> `OVERLAP` (PO-approved RQ-01).
* Battery `unknown` with `Start = now` makes V1 unusable under PO-approved RQ-16. If `SecondVehicle = healthy`, 201 is allowed only on V2; otherwise the result is `VEHICLE_UNAVAILABLE`.

## Step 3 - the allowed outcome

Let `F` be the set of faults found in steps 1-2.

| Situation | Allowed outcome |
|---|---|
| `F` empty | `201 CONFIRMED`; the vehicle is an element of `U`; start/end as requested; one new committed booking |
| exactly one fault | that fault's code only; nothing stored |
| several faults | a refusal whose code is the code of **one of** the faults in `F`; nothing stored; 201 is forbidden |
| `HubOwner = foreign` (any other faults) | `HUB_NOT_FOUND`, or a request fault (R1, R2) code; **201 and every 409 code are forbidden** (they would reveal that the hub exists) |
| always | a refusal never changes the committed state; the body never mentions the other organization |

When `F` is empty and several vehicles are in `U`, group candidates with raw previous-booking `end_at`-to-request-start gap >=60 minutes (including no preceding reservation) before candidates with a shorter gap. Group 1 compares fresh battery descending then gap descending; group 2 compares gap descending then fresh battery descending. Unknown/stale battery placement and ascending identifier/id ties remain. The threshold is fixed and is not an eligibility rule. This is the PO-approved revision 2 oracle (2026-12-16) and requires independent QA review; refusal vectors do not assert ranking unless the row explicitly defines enough candidate facts.

## Worked rows (hand-computed, to be re-derived by the reviewer)

| Row | Faults | Expected |
|---|---|---|
| own, future, normal, below, active, AVAILABLE, own_org, high, free, none | none | 201 on V1 |
| as above, but VehicleState=MAINTENANCE, SecondVehicle=none | V | `VEHICLE_UNAVAILABLE` |
| as above, but VehicleState=MAINTENANCE, SecondVehicle=healthy | none | 201 on V2 |
| as the first, Start=now, Battery=below_min, none | V | `VEHICLE_UNAVAILABLE` |
| as the first, Start=future, Battery=below_min, none | none | 201 on V1 (no future battery check) |
| as the first, Start=now, Battery=at_min | none | 201 on V1 |
| as the first, Quota=at, TimeFree=blocked | Q, T | `QUOTA_EXCEEDED` or `OVERLAP`; nothing stored |
| as the first, Duration=over_max, Start=beyond_horizon | R1, R2 | `VALIDATION_FAILED` or `MAX_DURATION` |
| as the first, HubOwner=foreign, Quota=at | R3 | `HUB_NOT_FOUND` |
| as the first, Start=horizon_limit | none | 201 |

## Coverage evidence to keep

Feasible 2-way pairs: with the values above the full factorial has 34 560 rows and the 2-way model has 404 value pairs (sum over parameter pairs of the product of their value counts; computed, not generated). The 3-way sub-models have 154 value triples for `{Start, Battery, VehicleState, SecondVehicle}`. Report `covered/total` for pairs and for each sub-model after generation; since no constraint removes a pair, the denominator is the full 404.

Other sub-models: `{HubOwner, Allocation, Quota}` has 12. The two other models are small enough to run in full: quota/time/status 3 x 8 x 5 = 120 rows (oracle: the request is refused with `QUOTA_EXCEEDED` iff the existing booking counts, i.e. status `CONFIRMED` or `STARTED`, and its half-open interval intersects the request's, with quota 1 and other vehicles free; `COMPLETED_early` is pending XD-22), and role/resource/operation 7 x 4 x 3 = 84 rows (oracle: anonymous 401; non-employee roles 403 [proposed]; employee without department 403 for create [proposed]; foreign or unknown resource 404 with identical bodies; same-organization other user 404; own resource 2xx).

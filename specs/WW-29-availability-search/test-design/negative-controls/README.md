# Negative controls

Each row breaks one rule on purpose in production code, runs the WW-29 suites and restores the file. A suite that stays green accepts the broken rule.

```bash
specs/WW-29-availability-search/composition/compose.sh /path/to/tree
specs/WW-29-availability-search/test-design/negative-controls/run.py /path/to/tree [M1 M7 ...]
```

## Result

"Before" is the suite as the audit found it on 2026-12-16 (`91d548e`): 19 unit and 17 PostgreSQL tests for M1 to M9; for M10 and M11 only the 12 jqwik and PICT tests were run. "After" gives failing tests out of those run.

| # | Broken rule | Before | Unit, after | PostgreSQL, after |
|---|---|---|---|---|
| M0 | nothing (the suite must pass) | passes | 0/402 | 0/403 |
| M1 | search ignores the turnaround of the new request (BR22) | **survived** | 6/288 | 5/301 |
| M2 | search ignores the department's bookings in the quota (BR2) | **survived** | 12/288 | 14/301 |
| M3 | minimum battery is 0 in the search (BR4) | **survived** | 8/288 | 8/301 |
| M4 | list in reverse order (BR20) | **survived** | 175/402 | 176/403 |
| M5 | battery percentage never returned (AC1) | **survived** | 152/288 | 149/301 |
| M6 | an immediate start lists nothing (AC1) | **survived** | 49/288 | 47/301 |
| M7 | a cancelled booking still blocks the vehicle (BR1) | **survived** | 0/332 | 93/344 |
| M8 | other hubs farthest first (RQ-12) | **survived** | 5/402 | 3/403 |
| M9 | next free start ignores the quota (FR-014) | **survived** | 5/402 | 1/403 |
| M10 | intervals closed on the right (BR1) | **survived** | 1/332 | 0/344 |
| M11 | only bookings that start before the request overlap (BR1) | **survived** | 9/288 | 7/301 |
| M12 | a reading is never stale (BR5) | not run | 75/288 | 76/301 |
| M13 | another hub's vehicles counted from the caller's hub only (FR-014) | not run | 28/288 | 25/301 |
| M14 | a trip that used no time still uses quota | rule added later | 0/332 | 1/344 |
| M15 | a vehicle counts as rested only after more than 60 minutes (BR20) | rule added later | 18/402 | 17/403 |
| M16 | one rested vehicle changes the order of all (BR20 revision 1, revoked) | rule added later | 51/402 | 50/403 |
| M17 | a start in less than five minutes is accepted | rule added later | 1/402 | 0/403 |
| M18 | this very instant, written out, is not immediate | rule added later | 11/402 | 11/403 |
| M19 | a start in less than five minutes is suggested | rule added later | 3/402 | 0/403 |

The rows out of 288/301 ran before `8017744`, which added the test for M10, and before BR20 changed. The rows out of 332/344 ran on the composition of `ffa0a4b`. The rows out of 402/403 ran on `bdee749`, for the rules and the class that changed last (BR20 revision 2, the five-minute lead, RQ-21); the others were not repeated. Of the tests, only the two about the 150 ms limit were removed, with the limit itself.

## What the controls taught

- **M10 survived the first new suite too.** SQL filters the bookings before the domain sees them, so a wrong `BookingInterval.overlaps` had no effect on an answer. A direct property (`theSharedRuleAloneDecidesTheHalfOpenOverlap`) now holds the rule, and only that test fails under M10.
- **M7 and M14 live in SQL.** Unit tests cannot see them; they need PostgreSQL.
- **The PICT rows missed BR20 twice.** When the order first changed, the model stayed green and only the property test failed; it got a rival with more charge and a gap of 10, 59 or 60 minutes. Revision 2 again gave the same answers for every row until the vehicle itself could have rested an hour.

The controls are chosen by hand and prove only what they break. [Mutation testing](../mutation-testing.md) covers the rest of the code.

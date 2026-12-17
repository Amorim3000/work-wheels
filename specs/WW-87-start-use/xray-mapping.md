# WW-87 Xray preparation (WW-94)

The prepared mapping splits umbrella Test WW-94 into planned criterion Tests plus one cross-cutting Test. QA must create/identify real Xray keys before replacing the placeholders. This table is a mapping only; no key, import, run, or evidence is claimed.

| Planned Test | WW-94 source | Scope | Traceability / feature tags |
|---|---|---|---|
| `WW-94-AC1` | item 1 | Accepted hold before the trip is active | `-AC1`, `@AC1` |
| `WW-94-AC2` | item 2 | Battery, eligibility, replacement, no alternative | `-AC2`, `@AC2` |
| `WW-94-AC3` | none | Immediate use without a booking | `-AC3`, `@AC3` |
| `WW-94-AC4` | item 6 | Double tap and retries: one trip, one hold | `-AC4`, `@AC4` |
| `WW-94-AC5` | none | Another employee's booking cannot be started | `-AC5`, `@AC5` |
| `WW-94-AC6` | none | No-show release; start against release | `-AC6`, `@AC6` |
| `WW-94-AC7` | none | Vehicle reserved when the window opens | `-AC7`, `@AC7` |
| `WW-94-AC8a` | item 3 | Refused deposit: no trip, booking kept, retry allowed | `-AC8a`, `@AC8` |
| `WW-94-AC8b` | item 4 | Unknown payment: no trip, the retry makes one hold | `-AC8b`, `@AC8` |
| `WW-94-AC8c` | item 5 | Booking ends without a trip: the hold is released once or closed | `-AC8c`, `@AC8` |
| `WW-94-X` | none | Races, restart, SLO7, tenant isolation, test mode | `-X` |

Until QA creates those keys, every executable scenario of `features/booking/trip-start.feature` carries the existing umbrella key `@TEST_WW-94` plus its `@AC`. The mapping of `xray-preflight.py` reads these tags and aggregates the scenarios into one result; the per-criterion results exist only after the split. The import of the whole report is still refused while features of other stories carry `@TEST_pending`.

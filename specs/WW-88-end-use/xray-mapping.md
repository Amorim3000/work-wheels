# WW-88 Xray preparation (WW-95)

The prepared mapping splits umbrella Test WW-95 by acceptance criterion. QA must create/identify real Xray keys before replacing the placeholders. This table is a mapping only; no key, import, run, or evidence is claimed.

| Planned Test | WW-95 source | Scope | Traceability / feature tags |
|---|---|---|---|
| `WW-95-AC1` | item 2, release part of item 5 | Return to a hub with space: vehicle placed, available or in maintenance, deposit release recorded once | `-AC1`, `@AC1` |
| `WW-95-AC2` | item 1 | Full hub: refusal, one 15-minute extension, nearest hubs with space | `-AC2`, `@AC2` |
| `WW-95-AC3` | item 4 | Two returns for the last place: one completes | `-AC3`, `@AC3` |
| `WW-95-AC4` | none | Unknown hub or hub of another organization: same 404, nothing changes | `-AC4`, `@AC4` |
| `WW-95-AC5` | item 5 | Repeated return: completed once, one deposit release | `-AC5`, `@AC5` |
| `WW-95-AC6` | none | Warnings five minutes before the planned end and at the planned end | `-AC6`, `@AC6` |

WW-95 item 3 is a rationale, not a Test (see `traceability.md`). Until QA creates those keys, every executable scenario of `features/booking/trip-end.feature` carries the existing umbrella key `@TEST_WW-95` plus its `@AC`. The mapping of `xray-preflight.py` reads these tags and aggregates the scenarios into one result; the per-criterion results exist only after the split. The import of the whole report is still refused while features of other stories carry `@TEST_pending`.

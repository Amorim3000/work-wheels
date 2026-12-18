# Effect of removing the 150 ms limit of the alternatives — 2026-12-16

**This is a local comparison, not the SLO2 measurement** (WW-84, QA). Both versions ran on the same laptop in alternating order, but other work ran on it at the same time (load average 9 to 24 on 8 threads). Differences of a few tens of milliseconds mean nothing here.

- **With the limit:** `72f8bad`. **Without:** `c9c4cbf`. Both composed with `composition/compose.sh`.
- Dataset of `app/load/local/rehearse.py` (60 vehicles, 10,000 bookings), plus one organization with the most expensive search allowed: 20 start times tested and 10 other hubs examined, all in vain.
- Three rounds, 40 s measured after 20 s of warm-up for each load. The design asks for 5 minutes after 60 s.

## Results

p95 in milliseconds, one value per round.

| Load | With the limit | Without | Reading |
|---|---|---|---|
| **Mix of the SLO2 design**, 50 users | 195, 193, 81 | 173, 224, 209 | below 300 ms in every round |
| of which empty searches (29 to 40 per round) | 470, 226, 275 | 364, 280, 299 | at the edge of 300 ms in both versions |
| Only empty searches, 50 users, 1 to 3 s between them | 334, 155, 225 | 610, 511, 638 | **slower, above 300 ms** |
| Only the most expensive search, 1 user | 221, 207, 182 | 310, 361, 345 | **slower, above 300 ms** |
| Only the most expensive search, 50 users, 1 to 3 s between them | 355, 375, 336 | 3227, 3547, 1242 | **much slower** |

| Answers | With the limit | Without |
|---|---|---|
| Empty searches without the next free start (mix) | 15 %, 6 %, 0 % | 0 % |
| Empty searches without the next free start (only empty searches) | 26 %, 1 %, 2 % | 0 % |
| Right answers | 68 % to 99.7 % in these two loads | 100 % |
| Statements of the most expensive search | 47, 47, 77 (cut short) | 123, 124, 124 |

No request failed and the backend logged no error in either version.

## Conclusion

- In the mix that SLO2 describes, the p95 stays below 300 ms locally, and the answers are now complete.
- **There is a significant degradation when most searches are empty.** The limit hid that cost by leaving out suggestions. One search that needs all 20 start times and 10 hubs runs about 124 statements, and its p95 is above 300 ms even with a single user.
- The limit was not put back: that is the PO's decision (RQ-21). What bounds the cost now is the number of start times and hubs, and there is still no limit per user (RQ-21, open). Testing the start times with one read instead of several per start time would reduce it without cutting answers; that was not done here.
- WW-84 should measure the empty searches separately, on a machine that does nothing else.

## Reproduce

```bash
python3 compare.py <out> 3 40s limit=<jar of 72f8bad> nolimit=<jar of c9c4cbf>
```

Values of every round: [summary.json](summary.json).

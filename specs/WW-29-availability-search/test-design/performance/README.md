# Local rehearsal of SLO2 — 2026-12-16

**This is not the SLO2 measurement.** The load generator, PostgreSQL and the application shared one laptop, which also ran other containers. The dataset and the measurement that count belong to WW-84, and QA approves them. What this run can show: every answer is right under load, what the database reads for one search, and that nothing fails when 50 people search at once.

These runs had two rules that changed later the same day: the 150 ms limit of the alternatives, removed by the PO (RQ-21, [effect measured separately](no-time-limit-2026-12-16/README.md)), and the first revision of BR20.

## Reproduce

```bash
specs/WW-29-availability-search/composition/compose.sh /path/to/tree
cd /path/to/tree/app/backend && ./mvnw -DskipTests package && cd ../..
python3 app/load/local/rehearse.py --jar app/backend/target/work-wheels-backend-0.1.0-SNAPSHOT.jar --out /path/to/results --duration 2m --warm-up 30s
```

| | |
|---|---|
| Revision | WW-29 `68aad36`, composed with the pins of `compose.sh` |
| Dataset | synthetic, seed 292026, 60 vehicles, 10,000 bookings in 3 organizations, 3 vehicles with 1,000 old bookings each; sha256 `5273712c…9744` (times are relative, so the hash does not depend on the day) |
| Machine | Intel i5-8365U, 8 threads, 15 GB; OpenJDK 25.0.5.1, `postgres:18-alpine`, `grafana/k6:2.3.0` |
| Not as designed | 2 minutes after 30 s of warm-up instead of 5 minutes after 60 s; no booking writer, no open-model run, no cold cache |

## Answers and times

k6 compares each answer with the one computed from the dataset. Only for `start=now` is the structure checked and not the list, because the expected list moves with the clock.

| Run | Requests measured | Right answers | p95 | p99 | Limit of 300 ms |
|---|---|---|---|---|---|
| Mix of the design, 50 users, 1 to 3 s between searches | 3,001 | 100 % | 42 ms | 111 ms | met, locally |
| of which empty, with alternatives | 107 | 100 % | 106 ms | 200 ms | met, locally |
| Only empty searches, 50 users, no pause | 8,516 | 100 % | 1.48 s | 1.99 s | **not met** |

No request failed, the backend logged no error and no booking row changed.

The last run is a stress test, not a user population: 57 searches per second, each needing about 50 statements, use all the CPU. Before the correction of F1 this situation exhausted the connection pool. Now it slows down, and in 32 % of the answers there is no next free start because the 150 ms then allowed for alternatives ran out. Earlier runs on the same day, with other test stacks on the machine, gave p95 values of the mix between 70 and 205 ms; times from this machine should not be compared with each other.

## What one search reads

Pages do not depend on the load, so they can be compared. One normal search, from the plans PostgreSQL logged while the application ran (`auto_explain`):

| Read of `booking` | Pages before | Pages after | Rows discarded before | after |
|---|---|---|---|---|
| department's quota | 355 | 55 | 3,561 | 133 |
| overlapping bookings | 278 | 55 | 1,567 | 48 |
| previous booking of each vehicle | 278 | 48 | 0 | 0 |
| **total** | **911** | **158** | | |

Before, the reads went through the whole history: under row-level security PostgreSQL does not use the range operator `&&` as an index condition. The correction compares the two ends and adds one index (V23, AD-29-05). The third read also follows the BR20 change of the same day.

Statements for one request: 31 (found), 30 (now), 52 (empty). Twelve of the 31 are the telemetry, read vehicle by vehicle in `LatestTelemetryQuery`. The number grows with the vehicles of the type at the hub, which the design asks to avoid; that class belongs to telemetry and was not changed.

Files in [local-2026-12-16](local-2026-12-16/): `summary.json`, the k6 output, and the plans before and after.

# Building WW-29 before its dependencies are on main

WW-29 needs WW-13, WW-22, WW-23, WW-24, WW-30, WW-33, WW-86 and WW-91, which are in open pull requests. On its own this branch does not compile.

```bash
specs/WW-29-availability-search/composition/compose.sh /path/to/empty-directory [revision]
cd /path/to/empty-directory/app/backend && ./mvnw verify
```

`compose.sh` clones into the directory, merges pinned heads of those pull requests, adds the WW-29 change over `main` and commits the result there. It changes no branch of this repository and pushes nothing. The pins are in the script: the result does not move when the branches do.

| File | What it is |
|---|---|
| `dependency-test-adaptations.patch` | Tests of other stories that assume there is no booking table: the migration count (V22, V23), "has no bookings", the fake booking port. Each is the change its owner needs when booking merges. No assertion is removed. |
| `ww30-shared-fixes.patch` | For the WW-30 developer, below. |

## Fixes in code that WW-30 owns

Search and booking share `AvailabilityService`, `JdbcBookingRepository` and the alternatives of the 409 answer, so these defects are in both stories. They are fixed here once. WW-30's branch and worktree were not touched. To take them into WW-30 without merging WW-29, from a checkout at `12ddb51`:

```bash
git apply --index specs/WW-29-availability-search/composition/ww30-shared-fixes.patch
```

| Defect | Seen as | Test in the patch |
|---|---|---|
| Alternatives opened new connections while holding one | 12 parallel refusals exhausted the pool of 10 | search side: `SearchConnectionPoolIT` (WW-29) |
| The next free start stopped at the first limit | no suggestion when quota and vehicle free up at different times, or a later booking follows | `NextFreeStartAfterRefusalIT` |
| Other hubs at the same distance came in no fixed order | RQ-12 asks for the hub id | `NearestHubsTest` (WW-29) |
| Booking read only bearer tokens | every booking from the web application failed with a `NullPointerException`: the browser session holds an `OidcUser`, not a `Jwt` | `BrowserSessionBookingIT` |
| Quota and overlap reads went through all past bookings | 911 pages for one search on 10,000 bookings, now 158 ([evidence](../test-design/performance/README.md)) | the existing suites check the same results |
| What became free within the next 5 minutes was dropped from the next free start, also when the vehicle stays free | a later start, or none, was suggested | `NextFreeStartTest` (WW-29) |

The patch also carries a PO decision of 2026-12-16 ([RQ-21](../review-questions.md)): the alternatives lose their limit of 150 ms, on the search and on the 409 answers alike. The limits of 20 start times, 10 hubs examined and 3 suggested stay. WW-30's plan, research, review questions and REST contract are updated to say so.

The patch also changes four WW-30 tests. `CreateBookingIT` (two) and `BookingRelocationReassignmentIT` (one) still expected the order of BR20 revision 1, which the PO revoked. `BookingSteps` assumed a fake membership, a hub without coordinates and an `Instant` as SQL parameter; with the other pull requests merged those scenarios failed.

V23 is renumbered with the others before the merge (XD-20).

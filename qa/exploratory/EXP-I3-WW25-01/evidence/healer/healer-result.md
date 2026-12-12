The test is sound, and I changed no files.

**What the run showed.** The organizations request was matched and failed (`route-hits: 1`). The UI still rendered "Client Organizations 0" with no alert. The database holds 3 organizations. The two vehicles control variants pass, because there the page shows "Unavailable (NETWORK_ERROR)" or "Unavailable (ERROR)". So the failure injection works, and the page handles a vehicles failure correctly but not an organizations failure.

**Classification**

| Test | Classification | Evidence | Files changed |
|---|---|---|---|
| organizations abort | Product defect | The organizations call was aborted (hits = 1, request seen in the API call log). The UI showed "0" with no alert, while the database has 3. The vehicles controls show the page can display "Unavailable". The test expects a value other than "0", which matches ADR 0013 and the approved oracle. | None |
| organizations 503 | Product defect | Same as above, with an injected 503. The UI showed "0" and no alert. | None |
| vehicles abort (control) | Passes | The page shows "Unavailable (NETWORK_ERROR)". | None |
| vehicles 503 (control) | Passes | The page shows "Unavailable (ERROR)". | None |

**What to do next.** The two failing tests should stay red until the Fleet Overview shows the Client Organizations count as unavailable when the organizations source fails. I did not touch the product code. I did not weaken, skip or mark anything `fixme`.

**What I didn't check.** I did not read the frontend code to find why the organizations failure is turned into 0. I also did not re-run to rule out flakiness, but both organizations variants fail the same way and the injection is confirmed by the hit count.
Real run output for WW-25 acceptance scenarios (2026-11-19). The scenarios **fail** because WW-25 is not implemented; this is the expected, honest state.
- `cucumber-REQ_WW-25.json`: Cucumber JSON of the run with `-Dcucumber.filter.tags="@REQ_WW-25"` (7 failed, 1 pending/error).
- `mvn-verify-REQ_WW-25.txt`, `mvn-verify-default.txt`: filtered Maven output.
Never imported into Xray (no credentials, gap G-01).

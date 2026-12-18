# WW-30 PICT generation record

The outputs in this folder are generated test vectors. They have not been executed against the booking API and are not Xray results.

- Generator: Microsoft PICT, source revision `ab76c2548f551fcb46314e58653a1bd1172f3a72` (`https://github.com/microsoft/pict`), built locally with `g++`.
- Seed: `30` for each generated file (`/r:30`).
- Commands: `pict <model> /o:2|3 /r:30 > <output>`.
- `wm30-refusal-matrix-pairwise.tsv`: 732 rows; 404 of 404 possible pairs covered across 11 factors.
- `wm30-quota-time-state-3way.tsv`: all 120 rows of the 3 × 8 × 5 model.
- `wm30-role-tenant-operation-3way.tsv`: all 84 rows of the 7 × 4 × 3 model.
- `verify-generated.py` checks the pair coverage and full-factorial row sets using Python's standard library.

This verifies generation and coverage only. `SCN_AC6_18` still requires parameterized API execution against `expected-outcome-rule.md`; no outcome oracles were inferred from these generated rows.

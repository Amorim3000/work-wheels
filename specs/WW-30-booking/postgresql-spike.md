# PostgreSQL spike — WW-30 T003

**Status:** Executed on 2026-12-15 in a local isolated `postgres:18-alpine` container. Synthetic scratch database only; no application dataset.

## Questions and observations

- The migration role can run `CREATE EXTENSION btree_gist` after receiving `CREATE` on the database.
- On PostgreSQL 18, creating the test table in `public` also requires `GRANT CREATE ON SCHEMA public`; the first table creation failed with `permission denied for schema public` until that grant was added. This is separate from the extension privilege.
- A GiST exclusion constraint over `vehicle_id` and `tstzrange(start_at, blocked_until, '[)')` rejected intersecting intervals with SQLSTATE `23P01`. Adjacent half-open intervals were accepted.
- An insert whose exclusion check encountered another transaction's uncommitted status update waited on that update. With `lock_timeout = '150ms'`, it failed with SQLSTATE `55P03`; after the update committed, the constraint observed the committed state.
- A `SELECT ... FOR UPDATE` lock without a row update did not itself serialize the exclusion check: the insert continued to evaluate the existing committed row and returned `23P01`.

## Consequence for WW-30

The exclusion constraint remains the final database guard. Application row locks provide deterministic selection but do not replace the exclusion constraint. The transaction lock timeout must map to a clean busy response; the test confirms lock timeout behavior, not an end-to-end HTTP mapping.

## Evidence boundary

This records the observed local PostgreSQL 18 spike only. It is not a staging measurement, migration-role integration test, or evidence that every production privilege profile grants the same permissions. The independent database integration tests remain the verification for the application migration and RLS behavior.

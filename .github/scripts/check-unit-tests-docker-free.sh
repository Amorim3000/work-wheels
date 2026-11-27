#!/usr/bin/env bash
# Static guard: Surefire unit tests (*Test.java) must not use Testcontainers or the Postgres test configuration.
# Containers belong in *IT classes (Failsafe). Limit: indirect use through other helpers is not detected.
set -euo pipefail
cd "$(dirname "$0")/../../app/backend/src/test/java"
if hits="$(grep -rlE 'testcontainers|@Testcontainers|PostgresTestConfiguration|@ServiceConnection' --include='*Test.java' . || true)" && [ -n "$hits" ]; then
  echo "::error title=Docker in unit test::These *Test classes use Testcontainers; rename to *IT: $hits"
  exit 1
fi
echo "No *Test class references Testcontainers"

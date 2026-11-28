#!/usr/bin/env bash
# Regression tests for setup-env.sh: existing credentials and volumes are preserved, unknown passwords are never assumed.
# Docker is replaced by a stub (FAKE_VOLUMES lists the existing volumes, FAKE_DAEMON=down simulates a stopped daemon).
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
failures=0

fail() { echo "FAIL: $*" >&2; failures=$((failures + 1)); }
ok() { echo "ok: $*"; }

# A throwaway copy of the script next to the real example file and compose file, with a stub `docker` first on PATH.
sandbox=$(mktemp -d); trap 'rm -rf "$sandbox"' EXIT
mkdir -p "$sandbox/app/scripts" "$sandbox/bin"
cp "$here/setup-env.sh" "$sandbox/app/scripts/"; cp "$here/../.env.example" "$here/../compose.yml" "$sandbox/app/"
cat > "$sandbox/bin/docker" <<'STUB'
#!/usr/bin/env bash
case "$1" in
  volume)
    [[ ${FAKE_DAEMON:-up} == up ]] || { echo "Cannot connect to the Docker daemon" >&2; exit 1; }
    [[ -z ${FAKE_INSPECT_ERROR:-} ]] || { echo "$FAKE_INSPECT_ERROR" >&2; exit 1; }
    [[ " ${FAKE_VOLUMES:-} " == *" $3 "* ]] && exit 0
    echo "Error response from daemon: get $3: no such volume" >&2; exit 1 ;;
  run) cat >/dev/null; echo 'pbkdf2_sha256$fake-hash' ;;
  *) exit 1 ;;
esac
STUB
chmod +x "$sandbox/bin/docker"

run_setup() { (cd "$sandbox/app" && PATH="$sandbox/bin:$PATH" ./scripts/setup-env.sh "$@" 2>&1); }
fresh() { rm -f "$sandbox/app/.env" "$sandbox/app/.env.e2e"; unset FAKE_VOLUMES FAKE_DAEMON; }
value() { sed -n "s/^$1=//p" "$sandbox/app/.env" | tail -n 1 | tr -d "'"; }

# 1. Nothing exists yet: every secret is generated, the database password is random.
fresh
run_setup >/dev/null || fail "fresh setup failed"
[[ -n $(value DB_PASSWORD) && $(value DB_PASSWORD) != local-dev-only ]] && ok "fresh setup generates a random DB_PASSWORD" || fail "fresh setup kept the default DB_PASSWORD"

# 2. Complete env file and existing volumes: a second run changes nothing.
snapshot=$(cat "$sandbox/app/.env")
FAKE_VOLUMES="work-wheels_postgres_data work-wheels_authentik_postgres_data" run_setup >/dev/null
[[ $snapshot == "$(cat "$sandbox/app/.env")" ]] && ok "a complete env file is left untouched" || fail "a complete env file was modified"

# 3. Old env file relying on the compose default, volume exists: DB_PASSWORD is neither generated nor written.
sed -i '/^DB_PASSWORD=/d' "$sandbox/app/.env"
FAKE_VOLUMES="work-wheels_postgres_data work-wheels_authentik_postgres_data" run_setup >/dev/null || fail "setup with an existing database volume failed"
grep -q '^DB_PASSWORD=' "$sandbox/app/.env" && fail "DB_PASSWORD was written although the volume exists" || ok "DB_PASSWORD is not guessed when the volume exists"

# 4. The documented default stays as it is when the volume exists, and is replaced when it does not.
sed -i '/^DB_PASSWORD=/d' "$sandbox/app/.env"; echo 'DB_PASSWORD=local-dev-only' >> "$sandbox/app/.env"
FAKE_VOLUMES="work-wheels_postgres_data" run_setup >/dev/null
[[ $(value DB_PASSWORD) == local-dev-only ]] && ok "explicit default kept with an existing volume" || fail "explicit default replaced although the volume exists"
FAKE_VOLUMES="" run_setup >/dev/null
[[ $(value DB_PASSWORD) != local-dev-only ]] && ok "explicit default replaced when no volume exists" || fail "explicit default kept without a volume"

# 5. A real password is never replaced.
sed -i '/^DB_PASSWORD=/d' "$sandbox/app/.env"; echo "DB_PASSWORD='s3cret'" >> "$sandbox/app/.env"
FAKE_VOLUMES="work-wheels_postgres_data" run_setup >/dev/null
[[ $(value DB_PASSWORD) == s3cret ]] && ok "a configured DB_PASSWORD is preserved" || fail "a configured DB_PASSWORD was replaced"

# 6. Lost env file but the Authentik volume exists: refuse, create nothing (the secrets cannot be recovered from the volume).
fresh
FAKE_VOLUMES="work-wheels_authentik_postgres_data" run_setup >/dev/null && fail "setup accepted a missing Authentik secret with an existing volume" || ok "missing Authentik secret with an existing volume is refused"
[[ ! -e "$sandbox/app/.env" ]] && ok "the refusal creates no env file" || fail "the refusal created an env file"

# 7. Same for a single missing key in an existing file: the file is left byte for byte as it was.
fresh; run_setup >/dev/null; sed -i '/^AUTHENTIK_POSTGRES_PASSWORD=/d' "$sandbox/app/.env"; snapshot=$(cat "$sandbox/app/.env")
FAKE_VOLUMES="work-wheels_authentik_postgres_data" run_setup >/dev/null && fail "partial env file accepted" || ok "partial env file with an existing volume is refused"
[[ $snapshot == "$(cat "$sandbox/app/.env")" ]] && ok "the refusal leaves the env file unchanged" || fail "the refusal modified the env file"

# 8. Stopped Docker daemon while secrets are missing: abort before writing anything.
fresh
FAKE_DAEMON=down run_setup >/dev/null && fail "setup continued with the daemon down" || ok "a stopped daemon aborts setup"
[[ ! -e "$sandbox/app/.env" ]] && ok "no env file written while the daemon is down" || fail "env file written while the daemon is down"

# 8b. An inspect error that is not "no such volume", or no docker CLI at all, is not proof that the volume is absent.
fresh
FAKE_INSPECT_ERROR="permission denied" run_setup >/dev/null && fail "setup treated an inspect error as 'no volume'" || ok "an inspect error aborts setup"
[[ ! -e "$sandbox/app/.env" ]] && ok "no env file written after an inspect error" || fail "env file written after an inspect error"
mkdir -p "$sandbox/nodocker"
for tool in bash sed grep openssl paste tr cat dirname mktemp chmod rm head tail printf; do ln -sf "$(command -v "$tool")" "$sandbox/nodocker/$tool" 2>/dev/null; done
(cd "$sandbox/app" && PATH="$sandbox/nodocker" /bin/bash ./scripts/setup-env.sh >/dev/null 2>&1) && fail "setup continued without a docker CLI" || ok "a missing docker CLI aborts setup"
[[ ! -e "$sandbox/app/.env" ]] && ok "no env file written without docker" || fail "env file written without docker"

# 9. The isolated E2E stack looks at its own project's volumes, not the development ones.
fresh
FAKE_VOLUMES="work-wheels_authentik_postgres_data" ENV_FILE=.env.e2e run_setup >/dev/null && ok "E2E setup ignores the development volumes" || fail "E2E setup was blocked by a development volume"
fresh
FAKE_VOLUMES="work-wheels-e2e_authentik_postgres_data" ENV_FILE=.env.e2e run_setup >/dev/null && fail "E2E setup ignored its own volume" || ok "E2E setup refuses when its own volume exists"

# 10. A second stack: PORT_OFFSET shifts every host port and the public URL; BASE_PROJECT is remembered for the Makefile.
fresh
PORT_OFFSET=10 BASE_PROJECT=ww-second run_setup >/dev/null || fail "offset setup failed"
[[ $(value FRONTEND_HOST_PORT) == 3010 && $(value DB_HOST_PORT) == 5442 && $(value WW_PUBLIC_URL) == http://localhost:3010 ]] && ok "PORT_OFFSET shifts the dev ports and the public URL" || fail "PORT_OFFSET not applied"
[[ $(value WW_BASE_PROJECT) == ww-second ]] && ok "BASE_PROJECT is remembered in the env file" || fail "BASE_PROJECT not remembered"
fresh
PORT_OFFSET=abc run_setup >/dev/null && fail "a non-numeric PORT_OFFSET was accepted" || ok "a non-numeric PORT_OFFSET is refused"
fresh
run_setup >/dev/null; grep -q '^FRONTEND_HOST_PORT=' "$sandbox/app/.env" && fail "default setup wrote ports" || ok "default setup keeps the compose default ports"

((failures == 0)) && echo "setup-env: all checks passed" || { echo "setup-env: $failures check(s) failed" >&2; exit 1; }

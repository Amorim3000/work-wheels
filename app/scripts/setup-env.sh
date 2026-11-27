#!/usr/bin/env bash
# Idempotent env-file generator (default app/.env; ENV_FILE=.env.e2e for the isolated E2E stack).
# Existing values are never overwritten; only missing keys are added.
# Add a secret: append one line "KEY:generator" to GENERATED below.
#   base64-60 | hex-24 | hex-32 | password | bcrypt-hash[:SOURCE_KEY]  (SOURCE_KEY default WW_DEMO_PASSWORD;
#   despite the name it emits the Django hash authentik accepts, via the pinned authentik image)
set -euo pipefail
cd "$(dirname "$0")/.."

GENERATED=(
  AUTHENTIK_SECRET_KEY:base64-60
  AUTHENTIK_POSTGRES_PASSWORD:hex-24
  WW_DEMO_PASSWORD:password
  DB_PASSWORD:hex-24
  AUTHENTIK_BOOTSTRAP_PASSWORD_HASH:bcrypt-hash:WW_DEMO_PASSWORD
  WW_BACKEND_AK_TOKEN:hex-32
  WW_OIDC_CLIENT_SECRET:hex-32
)

ENV_FILE=${ENV_FILE:-.env}
# Compose project whose volumes this env file belongs to (`make setup` passes it; same defaults as the Makefile).
if [[ $ENV_FILE == .env.e2e ]]; then COMPOSE_PROJECT=${COMPOSE_PROJECT:-work-wheels-e2e}; else COMPOSE_PROJECT=${COMPOSE_PROJECT:-work-wheels}; fi
EXAMPLE=.env.example

# The E2E stack never shares ports, project, volumes or secrets with the development stack: alternative ports, and a
# public URL that matches the frontend port because the OIDC redirect URIs and the token issuer are derived from it.
E2E_FIXED=(
  WW_PUBLIC_URL=http://localhost:3100
  FRONTEND_HOST_PORT=3100
  BACKEND_HOST_PORT=8180
  AUTHENTIK_HTTP_PORT=9100
  MAILPIT_UI_PORT=8125
  MAILPIT_SMTP_PORT=1125
  DB_HOST_PORT=55433
  MQTT_HOST_PORT=11883
  WW_ACCESS_TOKEN_VALIDITY=minutes=15
)

# Value of KEY in .env, empty when absent, empty or still an example placeholder.
current() {
  local v
  v=$(sed -n "s/^$1=//p" "$ENV_FILE" | tail -n 1)
  v=${v#\'}; v=${v%\'}
  case "$v" in replace-with-*|local-dev-only) v= ;; esac
  printf '%s' "$v"
}

hash_password() {
  local image
  image=$(sed -n 's/^ *image: *\(ghcr.io\/goauthentik\/server:[^ ]*\).*/\1/p' compose.yml | head -n 1)
  printf '%s' "$1" | docker run --rm -i --entrypoint python "$image" -c \
    "import sys; from django.conf import settings; settings.configure()
from django.contrib.auth.hashers import make_password
print(make_password(sys.stdin.read()))"
}

generate() { # type [source-key]
  case "$1" in
    base64-60) openssl rand -base64 60 | tr -d '\n' ;;
    hex-24) openssl rand -hex 24 ;;
    hex-32) openssl rand -hex 32 ;;
    password) openssl rand -base64 18 | tr -d '/+=\n' ;;
    bcrypt-hash) hash_password "$(current "${2:-WW_DEMO_PASSWORD}")" ;;
    *) echo "setup-env: unknown generator '$1'" >&2; return 1 ;;
  esac
}

# The compose project's postgres volume already exists (initialized with the previous password). Without a docker CLI:
# assume not. The daemon was checked up front, so a failed inspect means "no volume".
database_volume_exists() {
  command -v docker >/dev/null 2>&1 && docker volume inspect "${COMPOSE_PROJECT}_postgres_data" >/dev/null 2>&1
}

# A stopped daemon is not "no volume": guessing would write a DB password the volume may reject. Checked before anything is
# written, so a failed run leaves the env file as it was.
if command -v docker >/dev/null 2>&1 && { [[ ! -f $ENV_FILE ]] || [[ -z $(current DB_PASSWORD) ]]; } && ! docker info >/dev/null 2>&1; then
  echo "setup: the Docker daemon is not reachable; start Docker and run 'make setup' again (nothing was changed)" >&2
  exit 1
fi

created=0
if [[ ! -f $ENV_FILE ]]; then
  # Seed from the example minus the generated keys (comments and optional knobs stay).
  pattern=$(printf '%s\n' "${GENERATED[@]%%:*}" | paste -sd'|')
  grep -Ev "^($pattern)=" "$EXAMPLE" > "$ENV_FILE" || true
  created=1
fi
chmod 600 "$ENV_FILE"

added=()
kept_db=0
for spec in "${GENERATED[@]}"; do
  key=${spec%%:*}; rest=${spec#*:}; type=${rest%%:*}; src=
  [[ $rest == *:* ]] && src=${rest#*:}
  [[ -n $(current "$key") ]] && continue
  # The database password is applied once, when the postgres volume is first initialized: replacing the old default
  # (explicit, or compose's fallback for an empty/missing key) would lock the backend and Flyway out of an existing volume.
  # With such a volume it is kept (rotating it needs `make reset`); without one a random password is generated as usual.
  if [[ $key == DB_PASSWORD ]] && database_volume_exists; then
    grep -qE "^DB_PASSWORD='?local-dev-only'?$" "$ENV_FILE" && continue
    sed -i "/^DB_PASSWORD=/d" "$ENV_FILE"; printf "DB_PASSWORD=local-dev-only\n" >> "$ENV_FILE"; kept_db=1
    continue
  fi
  value=$(generate "$type" "$src")
  # Drop an empty or placeholder line, then append (single quotes: hashes contain $).
  sed -i "/^$key=/d" "$ENV_FILE"
  printf "%s='%s'\n" "$key" "$value" >> "$ENV_FILE"
  added+=("$key")
done

if [[ $ENV_FILE == .env.e2e ]]; then
  for pair in "${E2E_FIXED[@]}"; do
    key=${pair%%=*}
    grep -qxF "$pair" "$ENV_FILE" && continue
    sed -i "/^$key=/d" "$ENV_FILE"; printf "%s\n" "$pair" >> "$ENV_FILE"; added+=("$key")
  done
fi

if ((created)); then echo "setup: created app/$ENV_FILE"; fi
if ((${#added[@]})); then echo "setup: generated ${added[*]}"; elif ((!kept_db)); then echo "setup: app/$ENV_FILE already complete, nothing changed"; fi
if ((kept_db)); then
  echo "setup: DB_PASSWORD set to the compose default local-dev-only, which the existing database volume was initialized with;" \
    "if the backend cannot authenticate, or to rotate it, run 'make reset' and remove that line" >&2
fi

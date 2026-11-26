#!/usr/bin/env bash
# Spring Boot on the host (Maven wrapper + DevTools) against the running infrastructure containers.
source "$(dirname "$0")/dev-env.sh"
require_infra
refuse_container backend

export DB_URL=jdbc:postgresql://localhost:${DB_HOST_PORT:-5432}/workwheels
# Ordinary role for the application (row-level security, ADR 0016); Flyway migrates as the schema owner.
export DB_USER=workwheels_app DB_PASSWORD=${DB_PASSWORD:-local-dev-only}
export DB_MIGRATION_USER=workwheels DB_MIGRATION_PASSWORD=${DB_PASSWORD:-local-dev-only}
export MQTT_BROKER_URI=tcp://localhost:${MQTT_HOST_PORT:-1883}
# The issuer is the public same-origin URL (what Authentik puts in `iss`); keys are fetched straight from Authentik.
export OIDC_ISSUER_URI=$WW_PUBLIC_URL/application/o/work-wheels/
export OIDC_JWK_SET_URI=http://localhost:$AUTHENTIK_HTTP_PORT/application/o/work-wheels/jwks/
export OIDC_AUDIENCE=work-wheels-api CORS_ALLOWED_ORIGIN=$WW_PUBLIC_URL
# Browser sign-in (BFF): confidential client; the secret is generated into app/.env by `make setup`.
export OIDC_TOKEN_URI=http://localhost:$AUTHENTIK_HTTP_PORT/application/o/token/ OIDC_CLIENT_SECRET=$WW_OIDC_CLIENT_SECRET
export WW_AK_URL=http://localhost:$AUTHENTIK_HTTP_PORT WW_AK_TOKEN=$WW_BACKEND_AK_TOKEN
export WW_SEED_ENABLED=${WW_SEED_ENABLED:-true}
export SPRING_MAIL_HOST=localhost SPRING_MAIL_PORT=${MAILPIT_SMTP_PORT:-1025}
export SERVER_PORT=$BACKEND_HOST_PORT

cd "$APP_DIR/backend"

# DevTools restarts the app when target/classes changes; this recompiles on source changes so saving a file is enough
# (no IDE needed). Plain polling: no extra dependency.
mkdir -p target && touch target/.ww-compiled
(
  while sleep 2; do
    if [[ -n $(find src/main -type f -newer target/.ww-compiled -print -quit) ]]; then
      touch target/.ww-compiled
      ./mvnw -B -q -ntp compile || echo "dev: compilation failed, fix the error and save again"
    fi
  done
) &
trap 'kill $! 2>/dev/null || true' EXIT INT TERM
./mvnw -B -ntp spring-boot:run

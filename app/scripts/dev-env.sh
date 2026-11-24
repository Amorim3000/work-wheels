#!/usr/bin/env bash
# Sourced by dev-backend.sh and dev-frontend.sh: loads app/.env (or $ENV_FILE) and checks the infrastructure is the one
# that is running. Nothing here starts, stops or recreates a container.
set -euo pipefail
APP_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
ENV_FILE=${ENV_FILE:-$APP_DIR/.env}
[[ -f $ENV_FILE ]] || { echo "dev: $ENV_FILE is missing, run 'make setup'" >&2; exit 1; }
set -a; source "$ENV_FILE"; set +a
PROJECT=${COMPOSE_PROJECT_NAME:-work-wheels}
export FRONTEND_HOST_PORT=${FRONTEND_HOST_PORT:-3000} BACKEND_HOST_PORT=${BACKEND_HOST_PORT:-8080}
export AUTHENTIK_HTTP_PORT=${AUTHENTIK_HTTP_PORT:-9000} WW_PUBLIC_URL=${WW_PUBLIC_URL:-http://localhost:$FRONTEND_HOST_PORT}

require_running() { # service
  docker ps --filter "label=com.docker.compose.project=$PROJECT" --filter "label=com.docker.compose.service=$1" --filter status=running --format x | grep -q x
}
require_infra() {
  for service in db authentik-server mailpit broker; do
    require_running "$service" || { echo "dev: infrastructure is not running ($service), run 'make infra-up'" >&2; exit 1; }
  done
}
refuse_container() { # service
  if require_running "$1"; then
    echo "dev: the containerized $1 is running and owns this port; stop it with 'docker compose -p $PROJECT --profile app stop $1' (or 'make down')" >&2
    exit 1
  fi
}

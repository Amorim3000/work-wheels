#!/usr/bin/env bash
# Vite on the host: the single public origin (proxy to the local backend and to Authentik), with hot reload.
source "$(dirname "$0")/dev-env.sh"
require_infra
refuse_container frontend

cd "$APP_DIR/frontend"
[[ -d node_modules ]] || npm ci --no-audit --no-fund
exec npx vite

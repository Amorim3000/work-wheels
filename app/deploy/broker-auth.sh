#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Creates the Mosquitto password file for one environment from the two MQTT passwords in its env file (WW-77, ADR 0015).
# Usage: app/deploy/broker-auth.sh /etc/work-wheels/stage.env /etc/work-wheels/stage/passwd
set -euo pipefail
env_file=${1:?env file}; out=${2:?output passwd file}
# shellcheck source=/dev/null
set -a; . "$env_file"; set +a
[ -n "${MQTT_PUB_PASSWORD:-}" ] && [ -n "${MQTT_SUB_PASSWORD:-}" ] || { echo "MQTT_PUB_PASSWORD and MQTT_SUB_PASSWORD must be set" >&2; exit 1; }
[ "$MQTT_PUB_PASSWORD" != "$MQTT_SUB_PASSWORD" ] || { echo "publisher and subscriber must not share a password" >&2; exit 1; }
out_dir=$(dirname "$out")
if [ ! -d "$out_dir" ]; then
  # Match the env-file owner so the environment's runner user (ww-stage / ww-demo) can traverse $out_dir for preflight,
  # while keeping the other runner user out (0700) and the passwd file itself 0600 owned by uid 1883.
  env_owner=$(stat -c '%u:%g' "$env_file")
  mkdir -p "$out_dir"
  chmod 0700 "$out_dir"
  chown "$env_owner" "$out_dir" 2>/dev/null || true
fi
umask 077
: > "$out"
# mosquitto_passwd runs in the broker image; the passwords reach it through the environment, never the command line.
docker run --rm -i -e PUB="$MQTT_PUB_PASSWORD" -e SUB="$MQTT_SUB_PASSWORD" --entrypoint sh eclipse-mosquitto:2 -c '
  mosquitto_passwd -b -c /tmp/p ww-telemetry-pub "$PUB" && mosquitto_passwd -b /tmp/p ww-telemetry-sub "$SUB" && cat /tmp/p' > "$out"
# The broker runs as uid 1883 in the image and refuses a password file other users can read.
chmod 0600 "$out"; chown 1883:1883 "$out" 2>/dev/null || echo "note: chown $out to uid 1883 as root before starting the broker" >&2
echo "wrote $out"

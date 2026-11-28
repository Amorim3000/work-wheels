#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Renders the Alertmanager config for one environment from its env file. The file holds the SMTP password, so it is written
# outside Git in a 0700 directory. Without a recipient and SMTP relay the route is NOT configured and this exits non-zero: an
# environment without alert routing must not be reported as monitored (human-provisioned dependency).
# Usage: app/deploy/render-alertmanager.sh /etc/work-wheels/stage.env /etc/work-wheels/stage/alertmanager.yml
set -euo pipefail
env_file=${1:?env file}; out=${2:?output file}
# shellcheck source=/dev/null
set -a; . "$env_file"; set +a
for v in ALERT_EMAIL_TO ALERT_SMTP_HOST ALERT_SMTP_FROM ALERT_SMTP_USER ALERT_SMTP_PASSWORD; do
  [ -n "${!v:-}" ] || { echo "alert routing not configured: $v is empty" >&2; exit 1; }
done
umask 077; mkdir -p "$(dirname "$out")"; chmod 0700 "$(dirname "$out")"
cat > "$out" <<YAML
route:
  receiver: human
  group_by: [alertname, environment]
  repeat_interval: 4h
receivers:
  - name: human
    email_configs:
      - to: "${ALERT_EMAIL_TO}"
        from: "${ALERT_SMTP_FROM}"
        smarthost: "${ALERT_SMTP_HOST}"
        auth_username: "${ALERT_SMTP_USER}"
        auth_password: "${ALERT_SMTP_PASSWORD}"
        send_resolved: true
YAML
# The Alertmanager container runs as nobody and must read the bind-mounted file, so the file is 0644; the 0700 directory keeps
# other users of the VM out.
chmod 0644 "$out"
echo "wrote $out"

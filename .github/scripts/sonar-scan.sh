#!/usr/bin/env bash
# Real SonarQube analysis of the backend with a blocking quality gate (WW-58).
# Fails closed: missing configuration is an error, never a silent skip.
# Usage: SONAR_TOKEN=... SONAR_HOST_URL=... SONAR_PROJECT_KEY=... [SONAR_ORGANIZATION=...] .github/scripts/sonar-scan.sh [extra -D args]
set -euo pipefail

missing=()
for v in SONAR_TOKEN SONAR_HOST_URL SONAR_PROJECT_KEY; do
  [ -n "${!v:-}" ] || missing+=("$v")
done
if [ "${#missing[@]}" -gt 0 ]; then
  echo "::error title=SonarQube not configured::Missing: ${missing[*]}. Quality gate NOT evaluated; this check fails closed. See doc/content/development/quality-gate.md"
  exit 2
fi

# SonarQube Cloud requires an organization key; a self-hosted SonarQube must not receive one.
org_args=()
if [ -n "${SONAR_ORGANIZATION:-}" ]; then
  org_args+=("-Dsonar.organization=$SONAR_ORGANIZATION")
elif [[ "$SONAR_HOST_URL" == *sonarcloud.io* ]]; then
  echo "::error title=SonarQube not configured::SONAR_HOST_URL is SonarQube Cloud but SONAR_ORGANIZATION is missing. Quality gate NOT evaluated; this check fails closed."
  exit 2
fi

# Sonar scanner Maven plugin version is pinned here because app/backend/pom.xml is not modified for it.
SONAR_PLUGIN="${SONAR_MAVEN_PLUGIN:-org.sonarsource.scanner.maven:sonar-maven-plugin:5.9.0.7382}"
BACKEND="$(cd "$(dirname "$0")/../../app/backend" && pwd)"

# The token is passed through the environment variable SONAR_TOKEN (read by the scanner), not on the command line.
exec mvn -B -ntp -f "$BACKEND/pom.xml" clean verify "$SONAR_PLUGIN:sonar" \
  -Dsonar.projectKey="$SONAR_PROJECT_KEY" \
  -Dsonar.host.url="$SONAR_HOST_URL" \
  "${org_args[@]}" \
  -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml \
  -Dsonar.qualitygate.wait=true \
  -Dsonar.qualitygate.timeout="${SONAR_QUALITYGATE_TIMEOUT:-300}" \
  "$@"

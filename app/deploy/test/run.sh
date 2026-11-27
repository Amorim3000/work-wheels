#!/usr/bin/env bash
# Regression tests for the delivery scripts (WW-77): manifest/passport validation, preflight, deploy/rollback, qualification.
# No Docker daemon needed: `docker` is a recording fake. Run: app/deploy/test/run.sh
set -uo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
pass=0; failed=0
ok()   { pass=$((pass+1)); }
bad()  { failed=$((failed+1)); echo "FAIL: $1"; }
expect_ok()   { local n=$1; shift; if "$@" >"$T/out" 2>&1; then ok; else bad "$n (exit nonzero): $(head -3 "$T/out")"; fi; }
expect_fail() { local n=$1 re=$2; shift 2; if "$@" >"$T/out" 2>&1; then bad "$n (unexpected success)"; elif grep -qE "$re" "$T/out"; then ok; else bad "$n (wrong reason): $(head -3 "$T/out")"; fi; }

SHA=0123456789abcdef0123456789abcdef01234567
D=sha256:$(printf 'a%.0s' {1..64})
manifest() { # manifest <file> [jq-filter]
  jq -n --arg sha "$SHA" --arg d "$D" '{schema_version:1,repository:"Owner/work-wheels",source_sha:$sha,validation:{run_id:"100",run_attempt:"1"},
    flyway_latest:8,scan:{result:"PASS"},images:(["backend","frontend","simulator"]|map({(.):{image:("ghcr.io/owner/work-wheels-"+.),digest:$d}})|add)}' \
    | jq "${2:-.}" > "$1"; }
passport() { # passport <file> [jq-filter]
  jq -n --arg sha "$SHA" '{schema_version:1,repository:"Owner/work-wheels",source_sha:$sha,event:"push",ref:"refs/heads/main",run_id:"100",run_attempt:"1",
    eligibility:{merge:true,release:false},checks:{"backend-unit":{required_for:["merge"],applicable:true,status:"PASS"},
    e2e:{required_for:["release"],applicable:true,status:"NOT_RUN"},xray:{required_for:["merge"],applicable:false,status:"N/A",reason:"no story scope"}}}' \
    | jq "${2:-.}" > "$1"; }

# --- manifest ---------------------------------------------------------------------------------------------------------
manifest "$T/m.json"
expect_ok   "manifest valid" "$here/validate-manifest.sh" "$T/m.json" "$SHA"
for case in 'bad digest|.images.backend.digest="sha256:abc"|digest' 'image with tag|.images.backend.image="ghcr.io/owner/work-wheels-backend:latest"|no tag' \
            'path trick|.images.frontend.image="ghcr.io/owner/../evil/work-wheels-frontend"|no tag' 'other registry|.images.simulator.image="docker.io/owner/work-wheels-simulator"|no tag' \
            'missing image|del(.images.simulator)|simulator' 'scan failed|.scan.result="FAIL"|scan' 'scan missing|del(.scan)|scan' 'extra image|.images.x=.images.backend|exactly' \
            'bad sha|.source_sha="main"|40 hex' 'no flyway|del(.flyway_latest)|flyway_latest'; do
  IFS='|' read -r name filter re <<<"$case"; manifest "$T/bad.json" "$filter"
  expect_fail "manifest rejects: $name" "$re" "$here/validate-manifest.sh" "$T/bad.json"
done
expect_fail "manifest rejects other expected sha" "does not match" "$here/validate-manifest.sh" "$T/m.json" ffffffffffffffffffffffffffffffffffffffff
echo '{' > "$T/junk.json"; expect_fail "manifest rejects junk" "not valid JSON" "$here/validate-manifest.sh" "$T/junk.json"

# --- passport ---------------------------------------------------------------------------------------------------------
passport "$T/p.json"
expect_ok   "passport valid (N/A with reason, release-only NOT_RUN tolerated)" "$here/verify-passport.sh" "$T/p.json" Owner/work-wheels "$SHA" 100 1
expect_fail "passport other sha"      "not the delivered commit" "$here/verify-passport.sh" "$T/p.json" Owner/work-wheels ffffffffffffffffffffffffffffffffffffffff 100 1
expect_fail "passport other run"      "run_id mismatch"          "$here/verify-passport.sh" "$T/p.json" Owner/work-wheels "$SHA" 101 1
expect_fail "passport other attempt"  "run_attempt mismatch"     "$here/verify-passport.sh" "$T/p.json" Owner/work-wheels "$SHA" 100 2
expect_fail "passport other repo"     "repository"               "$here/verify-passport.sh" "$T/p.json" Other/repo "$SHA" 100 1
for case in 'pull request|.event="pull_request"|not from a push to main' 'branch|.ref="refs/heads/x"|not from a push to main' 'merge false|.eligibility.merge=false|eligibility.merge' \
            'failed check|.checks["backend-unit"].status="FAIL"|backend-unit is FAIL' 'missing status|.checks["backend-unit"].status="MISSING"|MISSING' \
            'N/A no reason|del(.checks.xray.reason)|N/A reason' 'no checks|.checks={}|no checks' 'no eligibility|del(.eligibility)|eligibility.merge'; do
  IFS='|' read -r name filter re <<<"$case"; passport "$T/bad.json" "$filter"
  expect_fail "passport rejects: $name" "$re" "$here/verify-passport.sh" "$T/bad.json" Owner/work-wheels "$SHA" 100 1
done

# --- preflight ----------------------------------------------------------------------------------------------------------
mkdir -p "$T/bin" "$T/state"; touch "$T/passwd"
cat > "$T/bin/docker" <<'FAKE'
#!/usr/bin/env bash
# Recording fake of the docker CLI; behaviour is chosen with FAKE_* variables.
echo "$*" >> "$FAKE_LOG"
case "$*" in
  *" config -q"*) [ -z "${FAKE_CONFIG_FAIL:-}" ] ;;
  *" ps -q db"*) [ -z "${FAKE_DB_EXISTS:-}" ] || echo abc123 ;;
  *pg_dump*) [ -n "${FAKE_DUMP_FAIL:-}" ] && exit 1; echo PGDMP-fake ;;
  *pg_restore*) [ -z "${FAKE_RESTORE_FAIL:-}" ] ;;
  *psql*) echo "${FAKE_DB_VERSION:-8}" ;;
  *" pull"*) [ -z "${FAKE_PULL_FAIL:-}" ] ;;
  *" up "*) n=$(cat "$FAKE_STATE/up" 2>/dev/null || echo 0); echo $((n+1)) > "$FAKE_STATE/up"; [ -z "${FAKE_UP_FAIL_FIRST:-}" ] || [ "$n" -ne 0 ] ;;
  *) true ;;
esac
FAKE
cat > "$T/bin/smoke" <<'FAKE'
#!/usr/bin/env bash
echo "smoke $*" >> "$FAKE_LOG"; [ -z "${FAKE_SMOKE_FAIL:-}" ]
FAKE
chmod +x "$T/bin/docker" "$T/bin/smoke"
envfile() { # envfile <file> <port> <suffix>
  cat > "$1" <<ENVEOF
AUTHENTIK_SECRET_KEY=k$3
AUTHENTIK_POSTGRES_PASSWORD=a$3
AUTHENTIK_BOOTSTRAP_PASSWORD_HASH=h$3
WW_BACKEND_AK_TOKEN=t$3
WW_OIDC_CLIENT_SECRET=o$3
DB_PASSWORD=d$3
MQTT_PUB_PASSWORD=p$3
MQTT_SUB_PASSWORD=s$3
WW_BROKER_PASSWD_FILE=$T/passwd
FRONTEND_HOST_PORT=$2
WW_PUBLIC_URL=https://stage.work-wheels.test
WW_ENVIRONMENT=stage
ENVEOF
  chmod 600 "$1"; }
envfile "$T/stage.env" 3101 1
export WW_DOCKER="$T/bin/docker" WW_SMOKE="$T/bin/smoke" WW_STATE_PARENT="$T" WW_MIN_FREE_KB=1 FAKE_LOG="$T/log" FAKE_STATE="$T/state"
URL=https://stage.work-wheels.test
pf() { "$here/preflight.sh" stage "${E:-$T/stage.env}" "${M:-$T/m.json}" "${U-$URL}" "${O:-}"; }
expect_ok   "preflight ok" pf
U=http://stage.work-wheels.test expect_fail "preflight rejects http"  "https origin" pf
U=https://staging.example.invalid expect_fail "preflight rejects placeholder host" "placeholder" pf
U=https://x.work-wheels.test/path expect_fail "preflight rejects URL path" "https origin" pf
U="" expect_fail "preflight rejects missing URL" "https origin" pf
E=$T/missing.env expect_fail "preflight rejects missing env file" "does not exist" pf
chmod 644 "$T/stage.env"; expect_fail "preflight rejects world-readable env" "mode 600" pf; chmod 600 "$T/stage.env"
sed 's/^DB_PASSWORD=.*/DB_PASSWORD=/' "$T/stage.env" > "$T/empty.env"; chmod 600 "$T/empty.env"
E=$T/empty.env expect_fail "preflight rejects empty secret (name only)" "DB_PASSWORD is empty" pf
if grep -q 'd1' "$T/out"; then bad "preflight printed a secret value"; else ok; fi
sed 's/^DB_PASSWORD=.*/DB_PASSWORD=replace-with-a-random-database-password/' "$T/stage.env" > "$T/ph.env"; chmod 600 "$T/ph.env"
E=$T/ph.env expect_fail "preflight rejects template placeholder" "placeholder" pf
sed 's/^WW_ENVIRONMENT=.*/WW_ENVIRONMENT=demo/' "$T/stage.env" > "$T/wrongenv.env"; chmod 600 "$T/wrongenv.env"
E=$T/wrongenv.env expect_fail "preflight rejects env/name mismatch" "is not stage" pf
envfile "$T/demo.env" 3101 2; O=$T/demo.env expect_fail "preflight rejects shared port with other environment" "FRONTEND_HOST_PORT is shared" pf
envfile "$T/demo.env" 3102 2; O=$T/demo.env expect_ok "preflight accepts distinct environments" pf
manifest "$T/bad.json" '.images.backend.digest="x"'; M=$T/bad.json expect_fail "preflight rejects bad manifest" "digest" pf
FAKE_CONFIG_FAIL=1 expect_fail "preflight rejects non-rendering compose" "does not render" pf
expect_fail "preflight rejects unknown environment" "stage or demo" "$here/preflight.sh" prod "$T/stage.env" "$T/m.json" "$URL"

# --- deploy / rollback -----------------------------------------------------------------------------------------------
dep()  { rm -f "$FAKE_LOG" "$T/state/up"; WW_STATE_DIR="$T/st" "$here/deploy.sh" stage "$T/stage.env" "$T/m.json" "$URL"; }
calls() { grep -c "$1" "$FAKE_LOG" 2>/dev/null || true; }
rm -rf "$T/st"
expect_ok   "first deploy succeeds" dep
if [ -f "$T/st/deployed.json" ] && [ ! -f "$T/st/qualified.json" ]; then ok; else bad "first deploy records deployed only"; fi
if grep -q "first deploy" "$T/out"; then ok; else bad "first deploy states there is no rollback target"; fi

export FAKE_DB_EXISTS=1
expect_ok   "deploy with backup" dep
if ls "$T"/st/backups/*.dump >/dev/null 2>&1; then ok; else bad "backup file written"; fi
FAKE_RESTORE_FAIL=1 expect_fail "unverifiable backup refuses to deploy" "backup could not be verified" dep
if [ "$(calls ' pull')" = 0 ]; then ok; else bad "nothing pulled when the backup is unverified"; fi

# failure with no qualified release: failed, no recovery, nothing reset
rm -f "$T/st/qualified.json"
FAKE_PULL_FAIL=1 expect_fail "pull failure fails and asks for manual recovery" "manual recovery needed" dep
if [ -f "$T/st/failed.json" ]; then ok; else bad "failed.json recorded"; fi
# qualify, then fail the next candidate: compatible schema restores the qualified release but the run stays failed
printf '{"checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"NOT_RUN","reason":"interface pending"}},"scope":"baseline","baseline_approval":{"approved_by":"PO","reference":"JIRA-1"}}' > "$T/q.json"
q() { WW_STATE_DIR="$T/st" "$here/qualify.sh" stage "${QM:-$T/m.json}" "${QQ:-$T/q.json}"; }
dep   # a healthy deploy of m.json so deployed.json matches what is qualified
expect_ok "qualify the deployed release" q
manifest "$T/m2.json" '.source_sha="fedcba9876543210fedcba9876543210fedcba98" | .images.backend.digest="sha256:'"$(printf 'b%.0s' {1..64})"'"'
dep2() { rm -f "$FAKE_LOG" "$T/state/up"; WW_STATE_DIR="$T/st" "$here/deploy.sh" stage "$T/stage.env" "$T/m2.json" "$URL"; }
FAKE_UP_FAIL_FIRST=1 expect_fail "unhealthy candidate fails the run" "DEPLOY FAILED: services did not become healthy" dep2
if grep -q "restored to qualified release 0123456789ab" "$T/out"; then ok; else bad "compatible schema restores the qualified release"; fi
if [ "$(calls ' up ')" = 2 ]; then ok; else bad "exactly one recovery up (got $(calls ' up '))"; fi
FAKE_UP_FAIL_FIRST=1 FAKE_DB_VERSION=9 expect_fail "incompatible migration refuses automatic rollback" "Automatic rollback refused: database schema is at V9" dep2
if [ "$(calls ' up ')" = 1 ]; then ok; else bad "images not reverted when the schema is incompatible"; fi
FAKE_SMOKE_FAIL=1 expect_fail "failing smoke fails the run with its own reason" "smoke test failed" dep2
if [ "$(jq -r .source_sha "$T/st/qualified.json")" = "$SHA" ]; then ok; else bad "qualified release unchanged by a failed candidate"; fi
# a second deployment of the same environment is refused while one holds the lock
( exec 9>"$T/st/lock"; flock -n 9; WW_STATE_DIR="$T/st" "$here/deploy.sh" stage "$T/stage.env" "$T/m2.json" "$URL" >"$T/out" 2>&1 ) && bad "lock" \
  || { if grep -q "another deployment" "$T/out"; then ok; else bad "second deployment refused while locked"; fi; }
# the other environment keeps its own state
rm -rf "$T/st2"; sed 's/^WW_ENVIRONMENT=.*/WW_ENVIRONMENT=demo/;s/^FRONTEND_HOST_PORT=.*/FRONTEND_HOST_PORT=3102/;s/\(PASSWORD\|SECRET\|TOKEN\|HASH\|KEY\)=\(.*\)/\1=\2x/' "$T/stage.env" > "$T/d.env"
chmod 600 "$T/d.env"
FAKE_DB_EXISTS="" WW_STATE_DIR="$T/st2" "$here/deploy.sh" demo "$T/d.env" "$T/m.json" "$URL" "$T/stage.env" >"$T/out" 2>&1
if [ -f "$T/st2/deployed.json" ] && [ ! -f "$T/st2/qualified.json" ]; then ok; else bad "demo keeps its own state: $(head -3 "$T/out")"; fi

# --- qualify ------------------------------------------------------------------------------------------------------------
QM=$T/m2.json expect_fail "qualify refuses other digests" "differ from the manifest" q
printf '{"checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"FAIL"}},"scope":"baseline"}' > "$T/qf.json"; QQ=$T/qf.json expect_fail "qualify refuses a failing check" "e2e=FAIL" q
printf '{"checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"PASS"},"slo":{"status":"NOT_RUN"}},"scope":"baseline","baseline_approval":{"approved_by":"PO","reference":"x"}}' > "$T/qn.json"; QQ=$T/qn.json expect_fail "qualify refuses NOT_RUN without reason" "NOT_RUN check needs a reason" q
printf '{"checks":{"e2e":{"status":"PASS"},"security":{"status":"PASS"}},"scope":"baseline"}' > "$T/qs.json"; QQ=$T/qs.json expect_fail "qualify requires smoke" "required checks absent: smoke" q
printf '{"checks":{"smoke":{"status":"PASS"}},"scope":"baseline"}' > "$T/qo.json"; QQ=$T/qo.json expect_fail "qualify rejects smoke-only" "absent: security, e2e" q
printf '{"checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"PASS"}}}' > "$T/qc.json"; QQ=$T/qc.json expect_fail "qualify requires a stated scope" "scope must be stated" q
printf '{"checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"NOT_RUN","reason":"r"}},"scope":"baseline"}' > "$T/qa.json"; QQ=$T/qa.json expect_fail "qualify NOT_RUN needs recorded approval" "baseline_approval" q
printf '{"checks":{"smoke":{"status":"PASS"},"security":{"status":"FAIL"},"e2e":{"status":"PASS"}},"scope":"b"}' > "$T/qx.json"; QQ=$T/qx.json expect_fail "qualify refuses failing security" "security=FAIL" q
expect_ok   "qualify records the release" q
if [ "$(jq -r .manifest_sha256 "$T/st/qualified.json")" = "$(sha256sum "$T/m.json" | cut -d' ' -f1)" ]; then ok; else bad "qualification binds the manifest hash"; fi

# --- smoke ----------------------------------------------------------------------------------------------------------------
expect_fail "smoke requires an absolute URL" "usage" "$here/smoke.sh"
expect_fail "smoke rejects a relative host" "usage" "$here/smoke.sh" "localhost:3000"

echo "delivery scripts: $pass passed, $failed failed"
[ "$failed" = 0 ]

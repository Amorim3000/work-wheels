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
echo "$* [DOCKER_CONFIG=${DOCKER_CONFIG:-}]" >> "$FAKE_LOG"
case "$*" in
  *"compose version"*) exit 0 ;;
  *" config -q"*) [ -z "${FAKE_CONFIG_FAIL:-}" ] ;;
  *" ps -a -q db"*) [ -z "${FAKE_DB_STOPPED_FAIL:-}" ] || { echo "daemon error"; exit 1; }; [ -z "${FAKE_DB_STOPPED:-}" ] || echo def456 ;;
  *" ps -q db"*) [ -z "${FAKE_DB_PS_FAIL:-}" ] || { echo "daemon error"; exit 1; }; [ -z "${FAKE_DB_EXISTS:-}" ] || echo abc123 ;;
  *"volume ls"*) [ -z "${FAKE_VOL_FAIL:-}" ] || { echo "vol error"; exit 1; }; [ -z "${FAKE_DB_VOLUME:-}" ] || echo "work-wheels-stage_db_data" ;;
  *"login ghcr.io"*) [ -z "${FAKE_LOGIN_FAIL:-}" ] ;;
  *"logout ghcr.io"*) true ;;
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
touch "$T/passwd" "$T/passwd-demo"
envfile() { # envfile <file> <port> <suffix> [passwd-file]
  local pf_file=${4:-$T/passwd}
  cat > "$1" <<ENVEOF
AUTHENTIK_SECRET_KEY=k$3
AUTHENTIK_POSTGRES_PASSWORD=a$3
AUTHENTIK_BOOTSTRAP_PASSWORD_HASH=h$3
WW_BACKEND_AK_TOKEN=t$3
WW_OIDC_CLIENT_SECRET=o$3
DB_PASSWORD=d$3
MQTT_PUB_PASSWORD=p$3
MQTT_SUB_PASSWORD=s$3
WW_BROKER_PASSWD_FILE=$pf_file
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
envfile "$T/demo.env" 3101 2 "$T/passwd-demo"; O=$T/demo.env expect_fail "preflight rejects shared port with other environment" "FRONTEND_HOST_PORT is shared" pf
envfile "$T/demo-shared-pw.env" 3102 2 "$T/passwd"; O=$T/demo-shared-pw.env expect_fail "preflight rejects shared broker passwd file" "WW_BROKER_PASSWD_FILE is shared" pf
envfile "$T/demo.env" 3102 2 "$T/passwd-demo"; O=$T/demo.env expect_ok "preflight accepts distinct environments" pf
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
NOW_TS=$(date -u +%FT%TZ)
printf '{"source_sha":"%s","environment":"stage","executed_at":"%s","checks":{"smoke":{"status":"PASS","evidence":"smoke ok","executed_at":"%s"},"security":{"status":"PASS","evidence":"trivy ok","executed_at":"%s"},"e2e":{"status":"NOT_RUN","reason":"interface pending"}},"scope":"baseline","baseline_approval":{"approved_by":"PO","reference":"JIRA-1"}}' "$SHA" "$NOW_TS" "$NOW_TS" "$NOW_TS" > "$T/q.json"
q() { WW_STATE_DIR="$T/st" "$here/qualify.sh" stage "${QM:-$T/m.json}" "${QQ:-$T/q.json}"; }
dep   # a healthy deploy of m.json so deployed.json matches what is qualified
expect_ok "qualify the deployed release" q
manifest "$T/m2.json" '.source_sha="fedcba9876543210fedcba9876543210fedcba98" | .images.backend.digest="sha256:'"$(printf 'b%.0s' {1..64})"'"'
dep2() { rm -f "$FAKE_LOG" "$T/state/up"; WW_STATE_DIR="$T/st" "$here/deploy.sh" stage "$T/stage.env" "$T/m2.json" "$URL"; }
FAKE_UP_FAIL_FIRST=1 expect_fail "unhealthy candidate fails the run" "DEPLOY FAILED: services did not become healthy" dep2
if grep -q "restored to qualified release 0123456789ab" "$T/out"; then ok; else bad "compatible schema restores the qualified release"; fi
if [ "$(jq -r .source_sha "$T/st/deployed.json")" = "$SHA" ] && [ "$(jq -r .restored_from_rollback "$T/st/deployed.json")" = "true" ]; then ok; else bad "deployed.json updated after rollback"; fi
if [ "$(calls ' up ')" = 2 ]; then ok; else bad "exactly one recovery up (got $(calls ' up '))"; fi
FAKE_UP_FAIL_FIRST=1 FAKE_DB_VERSION=9 expect_fail "incompatible migration refuses automatic rollback" "Automatic rollback refused: database schema is at V9" dep2
if [ "$(calls ' up ')" = 1 ]; then ok; else bad "images not reverted when the schema is incompatible"; fi
FAKE_SMOKE_FAIL=1 expect_fail "failing smoke fails the run with its own reason" "smoke test failed" dep2
if [ "$(jq -r .source_sha "$T/st/qualified.json")" = "$SHA" ]; then ok; else bad "qualified release unchanged by a failed candidate"; fi
# a second deployment of the same environment is refused while one holds the lock
( exec 9>"$T/st/lock"; flock -n 9; WW_STATE_DIR="$T/st" "$here/deploy.sh" stage "$T/stage.env" "$T/m2.json" "$URL" >"$T/out" 2>&1 ) && bad "lock" \
  || { if grep -q "another deployment" "$T/out"; then ok; else bad "second deployment refused while locked"; fi; }
# the other environment keeps its own state
rm -rf "$T/st2"; sed "s/^WW_ENVIRONMENT=.*/WW_ENVIRONMENT=demo/;s/^FRONTEND_HOST_PORT=.*/FRONTEND_HOST_PORT=3102/;s|^WW_BROKER_PASSWD_FILE=.*|WW_BROKER_PASSWD_FILE=$T/passwd-demo|;s/\\(PASSWORD\\|SECRET\\|TOKEN\\|HASH\\|KEY\\)=\\(.*\\)/\\1=\\2x/" "$T/stage.env" > "$T/d.env"
chmod 600 "$T/d.env"
FAKE_DB_EXISTS="" WW_STATE_DIR="$T/st2" "$here/deploy.sh" demo "$T/d.env" "$T/m.json" "$URL" "$T/stage.env" >"$T/out" 2>&1
if [ -f "$T/st2/deployed.json" ] && [ ! -f "$T/st2/qualified.json" ]; then ok; else bad "demo keeps its own state: $(head -3 "$T/out")"; fi

# --- qualify ------------------------------------------------------------------------------------------------------------
QM=$T/m2.json expect_fail "qualify refuses other digests" "differ from the manifest" q
printf '{"checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"},"e2e":{"status":"FAIL"}},"scope":"baseline"}' "$NOW_TS" "$NOW_TS" > "$T/qf.json"; QQ=$T/qf.json expect_fail "qualify refuses a failing check" "e2e=FAIL" q
printf '{"checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"},"e2e":{"status":"PASS","evidence":"e","executed_at":"%s"},"slo":{"status":"NOT_RUN"}},"scope":"baseline","baseline_approval":{"approved_by":"PO","reference":"x"}}' "$NOW_TS" "$NOW_TS" "$NOW_TS" > "$T/qn.json"; QQ=$T/qn.json expect_fail "qualify refuses NOT_RUN without reason" "NOT_RUN check needs a reason" q
printf '{"checks":{"e2e":{"status":"PASS","evidence":"e","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"}},"scope":"baseline"}' "$NOW_TS" "$NOW_TS" > "$T/qs.json"; QQ=$T/qs.json expect_fail "qualify requires smoke" "required checks absent: smoke" q
printf '{"checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"}},"scope":"baseline"}' "$NOW_TS" > "$T/qo.json"; QQ=$T/qo.json expect_fail "qualify rejects smoke-only" "absent: security, e2e" q
printf '{"checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"},"e2e":{"status":"PASS","evidence":"e","executed_at":"%s"}}}' "$NOW_TS" "$NOW_TS" "$NOW_TS" > "$T/qc.json"; QQ=$T/qc.json expect_fail "qualify requires a stated scope" "scope must be stated" q
printf '{"checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"},"e2e":{"status":"NOT_RUN","reason":"r"}},"scope":"baseline"}' "$NOW_TS" "$NOW_TS" > "$T/qa.json"; QQ=$T/qa.json expect_fail "qualify NOT_RUN needs recorded approval" "baseline_approval" q
printf '{"checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"FAIL"},"e2e":{"status":"PASS","evidence":"e","executed_at":"%s"}},"scope":"b"}' "$NOW_TS" "$NOW_TS" > "$T/qx.json"; QQ=$T/qx.json expect_fail "qualify refuses failing security" "security=FAIL" q
# Independent review regression: evidence-less final qualification MUST fail
printf '{"scope":"final","checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"PASS"}}}' > "$T/qfinal_bad.json"
QQ=$T/qfinal_bad.json expect_fail "qualify rejects evidence-less final scope" "required checks absent: slo" q
printf '{"scope":"final","checks":{"smoke":{"status":"PASS"},"security":{"status":"PASS"},"e2e":{"status":"PASS"},"slo":{"status":"PASS"}}}' > "$T/qfinal_noev.json"
QQ=$T/qfinal_noev.json expect_fail "qualify rejects final PASS without evidence/timestamp" "missing evidence or executed_at" q
printf '{"scope":"final","checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"},"e2e":{"status":"PASS","evidence":"e","executed_at":"%s"},"slo":{"status":"NOT_RUN","reason":"no vm"}},"baseline_approval":{"approved_by":"PO","reference":"J-1"}}' "$NOW_TS" "$NOW_TS" "$NOW_TS" > "$T/qfinal_nr.json"
QQ=$T/qfinal_nr.json expect_fail "qualify rejects NOT_RUN in final scope" "all checks must PASS" q
printf '{"scope":"final","checks":{"smoke":{"status":"PASS","evidence":"s","executed_at":"%s"},"security":{"status":"PASS","evidence":"t","executed_at":"%s"},"e2e":{"status":"PASS","evidence":"e","executed_at":"%s"},"slo":{"status":"PASS","evidence":"sl","executed_at":"%s"}}}' "$NOW_TS" "$NOW_TS" "$NOW_TS" "$NOW_TS" > "$T/qfinal_ok.json"
QQ=$T/qfinal_ok.json expect_ok "qualify accepts complete final scope with evidence and timestamps" q
expect_ok   "qualify records the release" q
if [ "$(jq -r .manifest_sha256 "$T/st/qualified.json")" = "$(sha256sum "$T/m.json" | cut -d' ' -f1)" ]; then ok; else bad "qualification binds the manifest hash"; fi

# --- smoke ----------------------------------------------------------------------------------------------------------------
expect_fail "smoke requires an absolute URL" "usage" "$here/smoke.sh"
expect_fail "smoke rejects a relative host" "usage" "$here/smoke.sh" "localhost:3000"

# Disposable local HTTP stub to prove smoke rejects HTML fallbacks, redirects and exposed metrics (AC08/FR04).
run_smoke_stub() {
  local mode=$1
  python3 - "$mode" "$here/smoke.sh" <<'PY'
import http.server, socketserver, subprocess, sys, threading

mode, smoke = sys.argv[1], sys.argv[2]

class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass
    def do_GET(self):
        if mode == "ok":
            if self.path == "/api/v1/status":
                self._send(200, "application/json", b'{"status":"UP"}')
            elif self.path == "/":
                self._send(200, "text/html; charset=utf-8", b"<!doctype html><html><body>ok</body></html>")
            elif self.path == "/application/o/work-wheels/.well-known/openid-configuration":
                iss = f'{{"issuer":"http://127.0.0.1:{self.server.server_address[1]}/application/o/work-wheels/"}}'.encode()
                self._send(200, "application/json", iss)
            elif self.path == "/v3/api-docs":
                self._send(200, "application/json", b'{"openapi":"3.1.0"}')
            else:
                self._send(404, "text/plain", b"not found")
        elif mode == "html-api":
            self._send(200, "text/html", b"<!doctype html><html><body>spa fallback</body></html>")
        elif mode == "redirect":
            self.send_response(302)
            self.send_header("Location", "/login")
            self.end_headers()
        elif mode == "metrics-leak":
            if self.path == "/actuator/prometheus":
                self._send(200, "text/plain", b"# HELP up scrape status\nup 1\n")
            elif self.path == "/api/v1/status":
                self._send(200, "application/json", b'{"status":"UP"}')
            elif self.path == "/":
                self._send(200, "text/html", b"<!doctype html><html></html>")
            else:
                iss = f'{{"issuer":"http://127.0.0.1:{self.server.server_address[1]}/"}}'.encode()
                self._send(200, "application/json", iss)
    def _send(self, code, ctype, body):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

with socketserver.TCPServer(("127.0.0.1", 0), Handler) as srv:
    port = srv.server_address[1]
    t = threading.Thread(target=srv.serve_forever, daemon=True)
    t.start()
    try:
        res = subprocess.run([smoke, f"http://127.0.0.1:{port}"], capture_output=True, text=True)
        print(res.stdout + res.stderr, end="")
        sys.exit(res.returncode)
    finally:
        srv.shutdown()
PY
}
expect_ok   "smoke accepts valid JSON/HTML/OIDC and non-exposed metrics" run_smoke_stub ok
SMOKE_CHECK_OPENAPI=true expect_ok "smoke accepts valid OpenAPI JSON when enabled" run_smoke_stub ok
expect_fail "smoke rejects HTML fallback on API" "expected JSON" run_smoke_stub html-api
expect_fail "smoke rejects 302 redirect on API" "got 302" run_smoke_stub redirect
expect_fail "smoke rejects publicly exposed /actuator/prometheus" "must not be publicly exposed" run_smoke_stub metrics-leak

# --- WW-131 preflight / deploy / DB / monitoring / isolated login / vm-readiness / promotion -----------------------------
U="https://user:pass@stage.work-wheels.test" expect_fail "preflight rejects URL credentials" "https origin" pf
sed 's/$/\nSTRIPE_SECRET_KEY=sk_live_secret/' "$T/stage.env" > "$T/live.env"; chmod 600 "$T/live.env"
E=$T/live.env expect_fail "preflight rejects Stripe live key" "sk_test_" pf
touch "$T/am.yml"
cat "$T/stage.env" > "$T/mon.env"
cat >> "$T/mon.env" <<MONEOF
WW_MONITORING_ENABLED=true
GRAFANA_ADMIN_PASSWORD=gpass1
GRAFANA_HOST_PORT=3201
WW_ALERTMANAGER_CONFIG=$T/am.yml
STRIPE_SECRET_KEY=sk_test_51DisposableKeyForTestsOnly
MONEOF
chmod 600 "$T/mon.env"
E=$T/mon.env expect_ok "preflight ok with monitoring enabled" pf
sed 's/^STRIPE_SECRET_KEY=.*/STRIPE_SECRET_KEY=sk_test_replace-with-test-key/' "$T/mon.env" > "$T/ph_stripe.env"; chmod 600 "$T/ph_stripe.env"
E=$T/ph_stripe.env expect_fail "preflight rejects placeholder Stripe test key" "placeholder" pf
sed 's/^WW_ENVIRONMENT=.*/WW_ENVIRONMENT=demo/;s/$/\nWW_BILLING_STUB=true/' "$T/mon.env" > "$T/demo_stub.env"; chmod 600 "$T/demo_stub.env"
expect_fail "preflight rejects WW_BILLING_STUB=true on demo" "not permitted on demo" "$here/preflight.sh" demo "$T/demo_stub.env" "$T/m.json" "$URL"

# Two-runner non-secret .meta.json isolation & fail-closed unreadable peer
expect_ok "export-env-meta exports non-secret metadata" "$here/export-env-meta.sh" "$T/mon.env" "$T/stage.meta.json"
if grep -q '"d1"' "$T/stage.meta.json"; then bad "export-env-meta leaked plaintext secret"; else ok; fi
O=$T/stage.meta.json E=$T/mon.env expect_fail "preflight detects shared secret via .meta.json" "is shared" pf
cp "$T/demo.env" "$T/unreadable.env"; chmod 000 "$T/unreadable.env"
# Skip unreadable test only when running as root (where chmod 000 is still readable)
if [ "$(id -u)" -ne 0 ]; then
  O=$T/unreadable.env expect_fail "preflight fails closed on unreadable peer env" "unreadable" pf
else
  ok
fi
chmod 600 "$T/unreadable.env"

sed 's/^WW_ALERTMANAGER_CONFIG=.*/WW_ALERTMANAGER_CONFIG=\/nonexistent\/am.yml/' "$T/mon.env" > "$T/monbad.env"; chmod 600 "$T/monbad.env"
E=$T/monbad.env expect_fail "preflight rejects missing alertmanager config" "WW_ALERTMANAGER_CONFIG" pf

# Monitoring overlay included, image vars passed BEFORE db inspection, and handoff published
dep_mon() { rm -f "$FAKE_LOG" "$T/state/up"; WW_STATE_DIR="$T/st_mon" WW_HANDOFF_DIR="$T/handoff_stage" "$here/deploy.sh" stage "$T/mon.env" "$T/m.json" "$URL"; }
FAKE_DB_EXISTS="" expect_ok "deploy with monitoring overlay succeeds" dep_mon
if grep -q "compose.monitoring.yml" "$FAKE_LOG"; then ok; else bad "deploy passes compose.monitoring.yml when enabled"; fi
if grep -q "DOCKER_CONFIG=/tmp/" "$FAKE_LOG"; then ok; else bad "deploy uses isolated temp DOCKER_CONFIG"; fi
if [ -f "$T/handoff_stage/deployed.json" ] && [ -f "$T/handoff_stage/handoff.sha256" ]; then ok; else bad "deploy publishes non-secret handoff"; fi

# Temp DOCKER_CONFIG removed even on failure
GHCR_TOKEN=fake_tok GHCR_USER=bot FAKE_PULL_FAIL=1 expect_fail "deploy pull fail with token" "image pull failed" dep_mon
tmp_cfg=$(grep -oE 'DOCKER_CONFIG=/tmp/[^] ]+' "$FAKE_LOG" | tail -1 | cut -d= -f2)
if [ -n "$tmp_cfg" ] && [ ! -d "$tmp_cfg" ]; then ok; else bad "temp DOCKER_CONFIG cleaned on exit ($tmp_cfg)"; fi

# DB inspection failure, stopped DB container, and persistent DB volume refuse first-deploy path
FAKE_DB_PS_FAIL=1 expect_fail "db ps error refuses deploy" "database inspection failed" dep2
FAKE_DB_EXISTS="" FAKE_DB_STOPPED=1 expect_fail "stopped db container refuses first deploy" "stopped" dep2
FAKE_DB_EXISTS="" FAKE_DB_VOLUME=1 expect_fail "existing db volume refuses first deploy" "persistent database volume" dep2

# vm-readiness.sh: official .runner has no labels (agentName + gitHubUrl only); labels come from GitHub API JSON
jq -n '{agentId:1,agentName:"deti-stage",poolId:1,poolName:"Default",serverUrl:"https://pipelines.actions.githubusercontent.com/x",gitHubUrl:"https://github.com/Amorim3000/work-wheels",workFolder:"_work"}' > "$T/dot-runner.json"
jq -n '{agentName:""}' > "$T/dot-runner-bad.json"
jq -n '{runners:[{name:"deti-stage",status:"online",labels:[{name:"self-hosted"},{name:"linux"},{name:"deti-vm"},{name:"staging"}]}]}' > "$T/api-runner-ok.json"
jq -n '{runners:[{name:"deti-stage",status:"online",labels:[{name:"self-hosted"},{name:"linux"},{name:"staging"}]}]}' > "$T/api-runner-bad.json"
expect_ok   "vm-readiness accepts realistic official .runner without labels" "$here/vm-readiness.sh" stage "$T/mon.env" "" "$T/dot-runner.json"
expect_fail "vm-readiness rejects incomplete .runner dotfile" "missing expected actions/runner fields" "$here/vm-readiness.sh" stage "$T/mon.env" "" "$T/dot-runner-bad.json"
expect_ok   "vm-readiness accepts valid GitHub API runner labels" "$here/vm-readiness.sh" stage "$T/mon.env" "" "$T/dot-runner.json" "$T/api-runner-ok.json"
expect_fail "vm-readiness rejects missing deti-vm label in GitHub API JSON" "missing required label: deti-vm" "$here/vm-readiness.sh" stage "$T/mon.env" "" "$T/dot-runner.json" "$T/api-runner-bad.json"

# build-promotion-qual.sh two-phase positive & negative controls (AC11)
dep   # ensure st/deployed.json matches m.json and st/qualified.json
WW_STATE_DIR="$T/st" WW_HANDOFF_DIR="$T/handoff_q" "$here/qualify.sh" stage "$T/m.json" "$T/q.json" >/dev/null
cp -f "$T/st/deployed.json" "$T/handoff_q/deployed.json"
(cd "$T/handoff_q" && sha256sum deployed.json qualified.json > handoff.sha256)
bpq_verify() { "$here/build-promotion-qual.sh" --verify-only "${SQ:-$T/handoff_q/qualified.json}" "${SD:-$T/handoff_q/deployed.json}" "${PM:-$T/m.json}" "${PSHA:-$SHA}" "${PATT:-1}"; }
expect_ok "build-promotion-qual --verify-only accepts valid handoff" bpq_verify
PATT=2 expect_fail "build-promotion-qual rejects run_attempt mismatch" "run_attempt mismatch" bpq_verify
expect_fail "build-promotion-qual --record refuses missing demo deployed.json" "demo deployed.json missing" \
  "$here/build-promotion-qual.sh" --record "$T/handoff_q/qualified.json" "$T/handoff_q/deployed.json" "$T/no-demo.json" "$T/m.json" "$SHA" 999 "$T/promo.json"
expect_ok "build-promotion-qual --record builds payload after demo deploy" \
  "$here/build-promotion-qual.sh" --record "$T/handoff_q/qualified.json" "$T/handoff_q/deployed.json" "$T/st2/deployed.json" "$T/m.json" "$SHA" 999 "$T/promo.json"
if jq -e '.promoted_from == "stage" and .checks.smoke.status == "PASS" and (.checks.smoke.executed_at != null) and .checks.security.status == "PASS" and .checks.e2e.status == "NOT_RUN"' "$T/promo.json" >/dev/null; then ok; else bad "promotion payload carries staging checks and timestamped demo smoke"; fi
# Tampered handoff checksum fails closed
cp -R "$T/handoff_q" "$T/handoff_bad"
echo " " >> "$T/handoff_bad/deployed.json"
SQ=$T/handoff_bad/qualified.json SD=$T/handoff_bad/deployed.json expect_fail "build-promotion-qual rejects tampered handoff checksum" "checksum verification failed" bpq_verify
# Expired qualification fails closed
jq '.qualified_at="2020-01-01T00:00:00Z"' "$T/st/qualified.json" > "$T/expired_qual.json"
SQ=$T/expired_qual.json SD=$T/st/deployed.json expect_fail "build-promotion-qual rejects expired qualification" "expired" bpq_verify
jq '.source_sha="fedcba9876543210fedcba9876543210fedcba98"' "$T/st/deployed.json" > "$T/stale-deployed2.json"
SQ=$T/st/qualified.json SD=$T/stale-deployed2.json expect_fail "build-promotion-qual rejects stale deployed stage" "stale qualification" bpq_verify
SQ=$T/st/qualified.json SD=$T/st/deployed.json PM=$T/m2.json expect_fail "build-promotion-qual rejects mixed manifest digests" "does not match|differ" bpq_verify
jq '.qualification.checks.security.status="FAIL"' "$T/st/qualified.json" > "$T/bad-qual.json"
SQ=$T/bad-qual.json SD=$T/st/deployed.json expect_fail "build-promotion-qual rejects failed stage check" "non-passing checks" bpq_verify
jq 'del(.qualification.checks.e2e)' "$T/st/qualified.json" > "$T/miss-qual.json"
SQ=$T/miss-qual.json SD=$T/st/deployed.json expect_fail "build-promotion-qual rejects missing mandatory check" "missing required checks: e2e" bpq_verify
SQ=$T/st/qualified.json SD=$T/st/deployed.json PSHA=fedcba9876543210fedcba9876543210fedcba98 expect_fail "build-promotion-qual rejects wrong SHA" "does not match" bpq_verify

# smoke.sh must reject an OIDC issuer whose scheme or origin differs from the probed URL
cat > "$T/bin/curl" <<'FAKECURL'
#!/usr/bin/env bash
hdr="" out="" url=""
while [ $# -gt 0 ]; do
  case "$1" in
    -D) hdr=$2; shift 2 ;;
    -o) out=$2; shift 2 ;;
    -w) shift 2 ;;
    --max-time) shift 2 ;;
    -sS) shift ;;
    *) url=$1; shift ;;
  esac
done
case "$url" in
  */api/v1/status)
    printf 'HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n' > "$hdr"
    printf '{"service":"work-wheels","release":"4e584af00cf1"}' > "$out"
    printf '200' ;;
  */)
    printf 'HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n' > "$hdr"
    printf '<!doctype html><html></html>' > "$out"
    printf '200' ;;
  */.well-known/openid-configuration)
    printf 'HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n' > "$hdr"
    printf '{"issuer":"%s"}' "${FAKE_OIDC_ISSUER}" > "$out"
    printf '200' ;;
  */actuator/prometheus)
    printf 'HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\n\r\n' > "$hdr"
    printf 'not found' > "$out"
    printf '404' ;;
  *)
    printf 'HTTP/1.1 404 Not Found\r\n\r\n' > "$hdr"
    printf '' > "$out"
    printf '404' ;;
esac
FAKECURL
chmod +x "$T/bin/curl"
expect_ok   "smoke accepts matching https OIDC issuer" env PATH="$T/bin:$PATH" FAKE_OIDC_ISSUER="https://stage.work-wheels.test/application/o/work-wheels/" "$here/smoke.sh" "https://stage.work-wheels.test"
expect_fail "smoke rejects http OIDC issuer behind https origin" "unexpected JSON payload" env PATH="$T/bin:$PATH" FAKE_OIDC_ISSUER="http://stage.work-wheels.test/application/o/work-wheels/" "$here/smoke.sh" "https://stage.work-wheels.test"
expect_fail "smoke rejects wrong-host OIDC issuer" "unexpected JSON payload" env PATH="$T/bin:$PATH" FAKE_OIDC_ISSUER="https://other.work-wheels.test/application/o/work-wheels/" "$here/smoke.sh" "https://stage.work-wheels.test"

# render-alertmanager.sh: strict TLS default + optional internal Mailpit mode without auth
cat > "$T/am-tls.env" <<'AMENV'
ALERT_EMAIL_TO=ops@example.test
ALERT_SMTP_FROM=alerts@example.test
ALERT_SMTP_HOST=smtp.example.test:587
ALERT_SMTP_USER=user
ALERT_SMTP_PASSWORD=pass
AMENV
cat > "$T/am-noauth.env" <<'AMENV'
ALERT_EMAIL_TO=devops-stage@work-wheels.local
ALERT_SMTP_FROM=alertmanager@work-wheels.local
ALERT_SMTP_HOST=mailpit:1025
ALERT_SMTP_REQUIRE_TLS=false
AMENV
cat > "$T/am-halfauth.env" <<'AMENV'
ALERT_EMAIL_TO=devops-stage@work-wheels.local
ALERT_SMTP_FROM=alertmanager@work-wheels.local
ALERT_SMTP_HOST=mailpit:1025
ALERT_SMTP_REQUIRE_TLS=false
ALERT_SMTP_USER=onlyuser
AMENV
cat > "$T/am-missing-auth.env" <<'AMENV'
ALERT_EMAIL_TO=ops@example.test
ALERT_SMTP_FROM=alerts@example.test
ALERT_SMTP_HOST=smtp.example.test:587
AMENV
cat > "$T/am-bad-tls.env" <<'AMENV'
ALERT_EMAIL_TO=ops@example.test
ALERT_SMTP_FROM=alerts@example.test
ALERT_SMTP_HOST=smtp.example.test:587
ALERT_SMTP_REQUIRE_TLS=maybe
AMENV
expect_ok   "render-alertmanager defaults to TLS with auth" "$here/render-alertmanager.sh" "$T/am-tls.env" "$T/am/tls.yml"
if grep -q 'auth_username: "user"' "$T/am/tls.yml" && ! grep -q 'require_tls: false' "$T/am/tls.yml"; then ok; else bad "TLS config carries auth without require_tls: false"; fi
expect_fail "render-alertmanager requires auth by default" "ALERT_SMTP_USER is empty" "$here/render-alertmanager.sh" "$T/am-missing-auth.env" "$T/am/missing.yml"
expect_ok   "render-alertmanager supports internal no-TLS no-auth sink" "$here/render-alertmanager.sh" "$T/am-noauth.env" "$T/am/noauth.yml"
if grep -q 'require_tls: false' "$T/am/noauth.yml" && ! grep -q 'auth_username:' "$T/am/noauth.yml"; then ok; else bad "no-TLS no-auth config omits auth and sets require_tls: false"; fi
expect_fail "render-alertmanager rejects half-configured auth" "must both be set or both empty" "$here/render-alertmanager.sh" "$T/am-halfauth.env" "$T/am/half.yml"
expect_fail "render-alertmanager rejects invalid ALERT_SMTP_REQUIRE_TLS" "must be true or false" "$here/render-alertmanager.sh" "$T/am-bad-tls.env" "$T/am/badtls.yml"

echo "delivery scripts: $pass passed, $failed failed"
[ "$failed" = 0 ]

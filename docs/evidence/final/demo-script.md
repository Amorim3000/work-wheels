# Work Wheels — DevOps Final Demonstration Script (~3 minutes)

Concise live walkthrough for the TQS defence on **2026-12-22**.

## Exact URLs to Keep Open Before Starting

- **Live staging app (UA campus network / VPN):** `https://deti-tqs-05.ua.pt` (`/api/v1/status` → `release: "9051902efaa6"`)
- **Published docs (GitHub Pages):** `https://amorim3000.github.io/work-wheels/`
- **Grafana (private loopback via SSH tunnel):**
  `ssh -i ~/.ssh/work-wheels-tqs -L 3201:127.0.0.1:3201 franciscocorreia@deti-tqs-05.ua.pt` → `http://localhost:3201`
- **Latest green CD run (`9051902e`):** `https://github.com/Amorim3000/work-wheels/actions/runs/51032151374`
- **SonarCloud:** `https://sonarcloud.io/project/overview?id=Amorim3000_work-wheels`
- **Before a live booking or trip on the VM (WW-309):** the simulator drains every battery to 0 % after about 48 min, so search for "now" and trip start find no vehicle (fresh reading ≥ 20 % required). PR #200 (recharge below 30 %) is deployed since 22 Dec (`9051902e`); if vehicles still show no charge, run `docker compose restart simulator` on the VM about 10 min before the defence.
- **Latest PDFs:** `docs/TQS26-Product-Specification-v3.pdf` · `docs/TQS26-Quality-Manual-v3.pdf`

## Track A — Live VM Demo (~3 min)

1. **CI/CD & Quality Passport (35 s):** Open run [`50886810905`](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) (`60a0139d`). Highlight **5,357 backend tests** (`1,478` unit + `3,879` IT), **603/603 Cucumber**, **96.0% JaCoCo**, **Sonar PASSED**, Trivy FS + 3 image scans (0 HIGH/CRITICAL), 3 SPDX SBOMs, `release-manifest.json`, and **5 consecutive automatic CD deploys** (`50856652251 → 50886810905`) via `[self-hosted, linux, deti-vm, staging]`.
2. **Real Live Bugs Caught by Deployment & D6 (35 s):** Briefly show PR [#196](https://github.com/Amorim3000/work-wheels/pull/196) (Nginx `X-Forwarded-Proto` broke HTTPS OIDC issuer → fixed + hardened `smoke.sh`) and PR [#199](https://github.com/Amorim3000/work-wheels/pull/199) (D6 Prometheus caught Stripe `2026-11-18.endive` HTTP `400` on `payment_method_types[]`, invisible to WireMock stubs → fixed + auto-deployed).
3. **Observability & SLOs (45 s):** Open Grafana (`http://localhost:3201`, dashboard `Work Wheels baseline & SLOs`). Show live `telemetry_mqtt_subscribed = 1`, `100` vehicles at `~10 msg/s`, 7 `promtool`-verified alert rules, and Loki logs from all 15 services. State the real SLO figures cleanly:
   - **SLO3 (live `4e584af0`):** `p95 = 0.453 s` (`< 5 s`), `10.175 msg/s`, `3,052` updates, `0` errors.
   - **SLO6 (live `4e584af0`):** **`121/121` = `100.0%`** over `30m22s` (`1,822 s`), `p95 = 203 ms`.
   - **SLO5 (live `5bf839a3`):** `mobility` `p95 = 123.6 ms`, `business-kpis` `p95 = 119.7 ms` (`< 800 ms`; note Wi-Fi drop caused 25 timeouts at `3m00s`).
   - **SLO8 (live `5bf839a3`, non-trip):** **3 screens** to confirmed booking, cross-tenant HTTP `404` on real UA hub.
   - **SLO4 & SLO7 (CI ITs, not remote):** `BookingConcurrencyIT` (`200` threads × `50` rounds), `PaymentDuplicationIT` + `OvertimeDuplicationIT` (`≥100` faults/retries, 0 duplicates).
4. **Controlled Outage & Recovery Evidence (35 s):** Show our recorded staging-only drill (`18:13:08Z → 18:16:07Z`): stop broker → Loki `MQTT disconnected` → Prometheus `TelemetryBrokerDisconnected` → Mailpit `[FIRING:1]` (`18:14:35Z`) → start broker → Loki `MQTT subscribed` → Mailpit `[RESOLVED]` (`18:16:05Z`), `applied_total` resumed `1,168 → 2,444`.
5. **Single-VM `demo` Trade-off & Rollback Safety (30 s):** Explain why `demo` is prepared and tested offline (`promote.yml`, `build-promotion-qual.sh`, two-user isolation) rather than running a second Authentik stack concurrently on `3.7 GiB` RAM (`1.5–1.7 GiB` free with full staging + monitoring). Mention `deploy.sh` refuses automatic rollback past an incompatible Flyway migration.

## Track B — Offline Fallback (~2 min)

If the campus network is unreachable during the presentation: open run `50886810905`, PRs #182/#196/#199, `docs/evidence/final/slo-evidence-2026-12-21.json`, and run `bash app/deploy/test/run.sh` + `python3 -m unittest app/deploy/test_slo_runner.py`.

## Probable Professor Technical Questions & Grounded Answers

- **Why does `curl https://deti-tqs-05.ua.pt` show an untrusted issuer without the Caddy root CA?**
  `deti-tqs-05.ua.pt` resolves to campus-private IP `192.168.160.29`, so Let's Encrypt HTTP-01 cannot reach it from the public internet. Caddy serves `tls internal`; our test clients explicitly trust the exported public root CA (`DETI-TQS-05-Caddy`) rather than disabling TLS verification (`-k`).
- **Why was `Delivery` skipped on `main` before WW-131?**
  Implicit `success()` checks transitive `e2e`, which is skipped on push. Replacing it with `!cancelled()` while preserving `needs.quality-gate.result == 'success'`, `event_name == 'push'`, and `ref == 'refs/heads/main'` fixed it safely.
- **Why don't PRs execute on the self-hosted runner?**
  The repository is public; untrusted PR code on a Docker-socket runner allows host compromise. PRs stay on ephemeral GitHub-hosted runners; only trusted `main` pushes target `[self-hosted, linux, deti-vm, staging]`.
- **How did you catch the Stripe `400` if CI passed 5,357 tests?**
  CI integration tests run against a controlled WireMock stub (`PaymentDuplicationIT`, `OvertimeDuplicationIT`) to exercise 100+ forced faults deterministically. Live qualification against the real Stripe `2026-11-18.endive` test-mode API surfaced `HTTP_400` via our D6 Prometheus counter, proving why live staging qualification complements CI stubs.
- **Why aren't `staging` and `demo` running simultaneously on the VM?**
  The DETI VM has `3.7 GiB` RAM. Running `staging` + full monitoring leaves `1.5–1.7 GiB` free; a second Authentik + Postgres + backend stack risks OOM. Per PO decision (21 Dec), we kept one stable live environment and verified the two-user promotion pipeline offline.

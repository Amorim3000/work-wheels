// SLO5 (product specification; Jira WW-164): p95 of the dashboard endpoints below 800 ms with 25 concurrent users.
// Endpoints: the two WW-26 dashboard reads. A fleet manager token is required (both routes are theirs).
//   BASE_URL=http://localhost:3000 TOKEN=$(python3 app/scripts/authentik_token.py --user ines.duarte) \
//     k6 run --summary-export=k6-summary.json app/load/k6-dashboards.js
// A run on a developer machine is a local measurement, not the reference environment of doc/content/qa/slo-and-load.md.
// The access token is short-lived: keep the run shorter than its lifetime, or the failed-request threshold fails.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TOKEN = __ENV.TOKEN || '';
const PAGES = ['/api/v1/dashboard/fleet', '/api/v1/dashboard/tickets'];
const params = (name) => ({ headers: { Authorization: `Bearer ${TOKEN}` }, tags: { name } });

export const options = {
  scenarios: {
    dashboards: { executor: 'constant-vus', vus: Number(__ENV.VUS || 25), duration: __ENV.DURATION || '3m' },
  },
  thresholds: {
    'http_req_duration{name:fleet}': ['p(95)<800'],
    'http_req_duration{name:tickets}': ['p(95)<800'],
    // Without samples a latency threshold passes vacuously.
    'http_reqs{name:fleet}': ['count>0'],
    'http_reqs{name:tickets}': ['count>0'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

// Refuses to measure a target that does not serve both dashboards to this caller.
export function setup() {
  if (!TOKEN) exec.test.abort('TOKEN is required. No measurement taken.');
  for (const path of PAGES) {
    const probe = http.get(`${BASE}${path}`, params('probe'));
    if (probe.status !== 200) exec.test.abort(`GET ${path} returned ${probe.status}. No measurement taken.`);
  }
}

export default function () {
  for (const [name, path] of [['fleet', PAGES[0]], ['tickets', PAGES[1]]]) {
    check(http.get(`${BASE}${path}`, params(name)), { [`${name} 200`]: (r) => r.status === 200 });
  }
  sleep(1); // one user reads both, then looks at them
}

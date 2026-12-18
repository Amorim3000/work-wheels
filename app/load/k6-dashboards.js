// SLO5 (product specification; Jira WW-164, WW-165): p95 of the dashboard endpoints below 800 ms with 25 concurrent users.
// Endpoints: the two WW-26 dashboard reads. A fleet manager token is required (both routes are theirs).
// The fleet manager is a platform role, so "mixed organizations" is the traffic, not the callers: the fleet read rotates
// between no filter, a client organization filter (cycling through the organizations the dashboard offers) and a
// vehicle type filter, the filters the screen supports. The organizations and types are read from the target in setup.
//   BASE_URL=http://localhost:3000 TOKEN=$(python3 app/scripts/authentik_token.py --user ines.duarte) \
//     k6 run --summary-export=k6-summary.json app/load/k6-dashboards.js
// WW-24 adds GET /api/v1/department-usage, with and without a period, when CLIENT_TOKENS holds one client manager token
// per organization (comma-separated; SLO5 population: 3 organizations, 6 departments, 60 vehicles, 10,000 bookings).
// While booking does not exist its sections are unavailable and the run is refused: ALLOW_UNAVAILABLE=1 measures the
// request path alone, which says nothing about SLO5.
// A run on a developer machine is a local measurement, not the reference environment of doc/content/qa/slo-and-load.md.
// The access token is short-lived: keep the run shorter than its lifetime, or the failed-request threshold fails.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TOKEN = __ENV.TOKEN || '';
const MIN_ORGS = Number(__ENV.MIN_ORGS || 2); // mixed: the synthetic dataset has 2 client organizations (plus the operator)
const FLEET = '/api/v1/dashboard/fleet';
const TICKETS = '/api/v1/dashboard/tickets';
const CLIENT_TOKENS = (__ENV.CLIENT_TOKENS || '').split(',').filter((t) => t);
const day = (offset) => new Date(Date.now() + offset * 24 * 3600 * 1000).toISOString().slice(0, 10);
const USAGE = [['usage', '/api/v1/department-usage'], ['usage_period', `/api/v1/department-usage?from=${day(-90)}&to=${day(0)}`]];
const params = (name, filter, token = TOKEN) => ({
  headers: { Authorization: `Bearer ${token}` },
  tags: filter ? { name, filter } : { name },
});
const usageThresholds = Object.fromEntries(
  (CLIENT_TOKENS.length ? USAGE : []).flatMap(([name]) => [
    [`http_req_duration{name:${name}}`, ['p(95)<800']],
    [`http_reqs{name:${name}}`, ['count>0']],
  ]),
);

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
    // The organization-filtered read is the "mixed organizations" part of WW-165; it must have run.
    'http_reqs{name:fleet,filter:client}': ['count>0'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    ...usageThresholds,
  },
};

// Refuses to measure a target that does not serve both dashboards to this caller, or that has too few organizations
// to mix. The probes are tagged apart and do not count toward the endpoint thresholds.
export function setup() {
  if (!TOKEN) exec.test.abort('TOKEN is required. No measurement taken.');
  const fleet = http.get(`${BASE}${FLEET}`, params('probe', 'none'));
  if (fleet.status !== 200) exec.test.abort(`GET ${FLEET} returned ${fleet.status}. No measurement taken.`);
  const tickets = http.get(`${BASE}${TICKETS}`, params('probe', 'none'));
  if (tickets.status !== 200) exec.test.abort(`GET ${TICKETS} returned ${tickets.status}. No measurement taken.`);
  const body = fleet.json();
  const clients = (body.clientOptions || []).map((c) => c.id);
  const types = body.typeOptions || [];
  if (clients.length < MIN_ORGS) {
    exec.test.abort(`The fleet dashboard offers ${clients.length} client organizations, at least ${MIN_ORGS} are needed. No measurement taken.`);
  }
  console.log(`target: ${clients.length} organizations, ${types.length} vehicle types, ${body.total} vehicles`);
  return { clients, types };
}

// One fleet read in three: no filter, one organization, one type; the organization and type move on every iteration
// so the 25 users spread over all of them.
function fleetQuery({ clients, types }) {
  const i = exec.scenario.iterationInTest;
  switch (i % 3) {
    case 1:
      return ['client', `?clientId=${clients[Math.floor(i / 3) % clients.length]}`];
    case 2:
      if (types.length > 0) return ['type', `?type=${encodeURIComponent(types[Math.floor(i / 3) % types.length])}`];
      return ['none', ''];
    default:
      return ['none', ''];
  }
  for (const token of CLIENT_TOKENS) {
    const probe = http.get(`${BASE}${USAGE[0][1]}`, params('probe', token));
    if (probe.status !== 200) exec.test.abort(`Department usage returned ${probe.status}. No measurement taken.`);
    const complete = probe.json('current.available') && probe.json('historical.available');
    if (!complete && !__ENV.ALLOW_UNAVAILABLE) exec.test.abort('Department usage has unavailable sections. No measurement taken.');
  }
}

export default function (data) {
  const [filter, query] = fleetQuery(data);
  check(http.get(`${BASE}${FLEET}${query}`, params('fleet', filter)), { 'fleet 200': (r) => r.status === 200 });
  check(http.get(`${BASE}${TICKETS}`, params('tickets', 'none')), { 'tickets 200': (r) => r.status === 200 });
  if (CLIENT_TOKENS.length) {
    const token = CLIENT_TOKENS[exec.vu.idInTest % CLIENT_TOKENS.length];
    for (const [name, path] of USAGE) {
      check(http.get(`${BASE}${path}`, params(name, undefined, token)), { [`${name} 200`]: (r) => r.status === 200 });
    }
  }
  sleep(1); // one user reads both, then looks at them
}

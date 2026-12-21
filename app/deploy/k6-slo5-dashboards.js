// WW-131 complementary k6 harness for SLO5 (Product Spec §4.2: personal dashboard AND client KPIs,
// p95 < 800 ms, 25 concurrent users). Preserves QA-owned app/load/k6-dashboards.js untouched.
// Requires separate role-appropriate tokens:
// - EMPLOYEE_TOKENS: comma-separated EMPLOYEE bearer tokens for GET /api/v1/me/mobility (WW-89)
// - CLIENT_MANAGER_TOKENS: comma-separated CLIENT_MANAGER bearer tokens for GET /api/v1/business-kpis (WW-90)
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';

const BASE = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const EMPLOYEE_TOKENS = (__ENV.EMPLOYEE_TOKENS || '').split(',').filter((t) => t);
const CLIENT_MANAGER_TOKENS = (__ENV.CLIENT_MANAGER_TOKENS || '').split(',').filter((t) => t);
const MOBILITY = '/api/v1/me/mobility';
const BUSINESS_KPIS = '/api/v1/business-kpis';

const params = (name, token) => ({
  headers: { Authorization: `Bearer ${token}` },
  tags: { name },
});

export const options = {
  scenarios: {
    slo5_dashboards: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 25),
      duration: __ENV.DURATION || '3m',
    },
  },
  thresholds: {
    'http_req_duration{name:mobility}': ['p(95)<800'],
    'http_req_duration{name:business_kpis}': ['p(95)<800'],
    'http_reqs{name:mobility}': ['count>0'],
    'http_reqs{name:business_kpis}': ['count>0'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

export function setup() {
  if (EMPLOYEE_TOKENS.length === 0) {
    exec.test.abort('EMPLOYEE_TOKENS must hold at least one EMPLOYEE bearer token for GET /api/v1/me/mobility.');
  }
  if (CLIENT_MANAGER_TOKENS.length === 0) {
    exec.test.abort(
      'CLIENT_MANAGER_TOKENS must hold at least one CLIENT_MANAGER bearer token for GET /api/v1/business-kpis.',
    );
  }
  const mobProbe = http.get(`${BASE}${MOBILITY}`, params('probe', EMPLOYEE_TOKENS[0]));
  if (mobProbe.status !== 200) {
    exec.test.abort(`GET ${MOBILITY} returned ${mobProbe.status} for EMPLOYEE token. No measurement taken.`);
  }
  const kpiProbe = http.get(`${BASE}${BUSINESS_KPIS}`, params('probe', CLIENT_MANAGER_TOKENS[0]));
  if (kpiProbe.status !== 200) {
    exec.test.abort(`GET ${BUSINESS_KPIS} returned ${kpiProbe.status} for CLIENT_MANAGER token. No measurement taken.`);
  }
  return {};
}

export default function () {
  const empToken = EMPLOYEE_TOKENS[(exec.vu.idInTest - 1) % EMPLOYEE_TOKENS.length];
  const cmToken = CLIENT_MANAGER_TOKENS[(exec.vu.idInTest - 1) % CLIENT_MANAGER_TOKENS.length];

  const mob = http.get(`${BASE}${MOBILITY}`, params('mobility', empToken));
  check(mob, { 'mobility 200': (r) => r.status === 200 });

  const kpis = http.get(`${BASE}${BUSINESS_KPIS}`, params('business_kpis', cmToken));
  check(kpis, { 'business-kpis 200': (r) => r.status === 200 });

  sleep(1);
}

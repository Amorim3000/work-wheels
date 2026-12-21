// WW-131 complementary k6 harness for SLO1 (booking flow).
// Preserves QA-owned app/load/k6-booking-flow.js untouched while emitting explicit per-outcome counters
// (booking_created_201, booking_business_refused, booking_technical_errors, booking_body_valid) consumed by
// app/deploy/k6-adapter.py so slo-runner.py never has to guess missing metrics.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

const BASE = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const TOKENS = (__ENV.TOKENS || '').split(',').filter((t) => t);
const MIN_ORGS = Number(__ENV.MIN_ORGS || 3);
const HUB_IDS = (__ENV.HUB_IDS || '').split(',').map((org) => org.split('|').filter((h) => h));
const TYPE = __ENV.VEHICLE_TYPE || 'ELECTRIC_BIKE';
const DURATION_MIN = 60;
const HOUR = 3600 * 1000;
const headersFor = (token) => ({ Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' });
const availabilityQuery = (hub, start) =>
  `hubId=${encodeURIComponent(hub)}&type=${encodeURIComponent(TYPE)}&start=${encodeURIComponent(start)}&durationMinutes=${DURATION_MIN}`;

const created201 = new Counter('booking_created_201');
const businessRefused = new Counter('booking_business_refused');
const technicalErrors = new Counter('booking_technical_errors');
const bodyValid = new Rate('booking_body_valid');

export const options = {
  scenarios: {
    booking_flow: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.DURATION || '5m',
    },
  },
  thresholds: {
    'http_req_duration{name:book}': ['p(95)<500'],
    'http_req_duration{name:search}': ['p(95)<300'],
    'http_reqs{name:book}': ['count>0'],
    'http_reqs{name:search}': ['count>0'],
    booking_created_201: ['count>0'],
    booking_business_refused: ['count>=0'],
    booking_technical_errors: ['count>=0'],
    booking_body_valid: ['rate==1'],
    http_req_failed: ['rate<0.01'],
  },
};

http.setResponseCallback(http.expectedStatuses(200, 201, 409, 422));

export function setup() {
  if (TOKENS.length < MIN_ORGS) {
    exec.test.abort(`TOKENS must hold at least ${MIN_ORGS} comma-separated bearer tokens; got ${TOKENS.length}.`);
  }
  const hubsByToken = TOKENS.map((token, i) => {
    if (__ENV.HUB_IDS) return HUB_IDS[i] || [];
    const list = http.get(`${BASE}/api/v1/hubs`, { headers: headersFor(token), tags: { name: 'probe' } });
    return list.status === 200 && Array.isArray(list.json()) ? list.json().map((h) => String(h.id)) : [];
  });
  if (hubsByToken.some((hubs) => hubs.length === 0)) {
    exec.test.abort('Every token organization must have at least one hub.');
  }
  const probe = http.get(`${BASE}/api/v1/availability?${availabilityQuery(hubsByToken[0][0], new Date(Date.now() + 24 * HOUR).toISOString())}`, {
    headers: headersFor(TOKENS[0]),
    tags: { name: 'probe' },
  });
  const body = probe.status === 200 ? probe.json() : null;
  if (!body || !Array.isArray(body.vehicles)) {
    exec.test.abort(`GET /api/v1/availability returned ${probe.status} without a vehicles array.`);
  }
  return { hubsByToken };
}

export default function (data) {
  const tokenIndex = (exec.vu.idInTest - 1) % TOKENS.length;
  const headers = headersFor(TOKENS[tokenIndex]);
  const start = new Date(Date.now() + (24 + ((exec.vu.idInTest * 7 + exec.scenario.iterationInTest) % 672)) * HOUR).toISOString();
  const hubs = data.hubsByToken[tokenIndex];
  const hubId = hubs[(exec.vu.idInTest + exec.scenario.iterationInTest) % hubs.length];

  const search = http.get(`${BASE}/api/v1/availability?${availabilityQuery(hubId, start)}`, { headers, tags: { name: 'search' } });
  const okSearch = check(search, { 'search 200': (r) => r.status === 200 });
  const vehicles = okSearch && Array.isArray(search.json().vehicles) ? search.json().vehicles : [];
  if (vehicles.length > 0) {
    const booking = http.post(
      `${BASE}/api/v1/bookings`,
      JSON.stringify({ hubId, type: TYPE, start, durationMinutes: DURATION_MIN }),
      { headers, tags: { name: 'book' } },
    );
    if (booking.status === 201) {
      created201.add(1);
      let valid = false;
      try {
        const b = booking.json();
        valid = typeof b.id === 'string' && b.id.length > 0 && b.status === 'CONFIRMED';
      } catch {
        valid = false;
      }
      bodyValid.add(valid);
    } else if (booking.status === 409 || booking.status === 422) {
      businessRefused.add(1);
      bodyValid.add(true);
    } else {
      technicalErrors.add(1);
      bodyValid.add(false);
    }
  }
  sleep(1);
}

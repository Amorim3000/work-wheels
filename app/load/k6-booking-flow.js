// PREPARED, NOT EXECUTED (2026-11-19). The search and booking endpoints do not exist on main yet.
// Critical flow for SLO1 (booking) and SLO2 (search) of the product specification (proposed, not yet
// approved by the Product Owner). See doc/content/qa/slo-and-load.md.
// Endpoints follow the product specification draft: GET /api/v1/vehicles, POST /api/v1/bookings.
// Run (needs a deployed instance with synthetic seed data and a bearer token):
//   BASE_URL=https://staging.example TOKEN=... k6 run --summary-export=k6-summary.json app/load/k6-booking-flow.js
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const HEADERS = { Authorization: `Bearer ${__ENV.TOKEN || ''}`, 'Content-Type': 'application/json' };
const HOUR = 3600 * 1000;

export const options = {
  scenarios: {
    booking_flow: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 50), // SLO1: 50 concurrent virtual users
      duration: __ENV.DURATION || '5m', // SLO1: 5 minutes
    },
  },
  thresholds: {
    // SLO1: p95 of POST /api/v1/bookings below 500 ms, error rate below 1 percent
    'http_req_duration{name:book}': [{ threshold: 'p(95)<500', abortOnFail: false }],
    // SLO2: p95 of GET /api/v1/vehicles below 400 ms
    'http_req_duration{name:search}': [{ threshold: 'p(95)<400', abortOnFail: false }],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

// 201 created, 409 and 422 are legitimate business refusals under contention (overlap, quota); anything else counts as failed.
http.setResponseCallback(http.expectedStatuses(200, 201, 409, 422));

// Refuses to run against a target without the critical flow, so a missing endpoint can never produce a passing result.
export function setup() {
  const probe = http.get(`${BASE}/api/v1/vehicles?from=${new Date(Date.now() + 24 * HOUR).toISOString()}&to=${new Date(Date.now() + 25 * HOUR).toISOString()}`, { headers: HEADERS, tags: { name: 'probe' } });
  if (probe.status !== 200) {
    exec.test.abort(`Critical flow not available: GET /api/v1/vehicles returned ${probe.status}. No measurement taken.`);
  }
}

export default function () {
  // Distinct one-hour slots per VU and iteration, 2..60 days ahead, to keep refusals realistic rather than guaranteed.
  const start = Date.now() + (48 + exec.vu.idInTest * 7 + exec.scenario.iterationInTest % 1400) * HOUR;
  const from = new Date(start).toISOString();
  const to = new Date(start + HOUR).toISOString();

  const search = http.get(`${BASE}/api/v1/vehicles?from=${from}&to=${to}`, { headers: HEADERS, tags: { name: 'search' } });
  const found = check(search, { 'search 200': (r) => r.status === 200 });
  const vehicles = found ? search.json() : [];
  if (Array.isArray(vehicles) && vehicles.length > 0) {
    const booking = http.post(`${BASE}/api/v1/bookings`, JSON.stringify({ vehicleId: vehicles[0].id, from, to }), { headers: HEADERS, tags: { name: 'book' } });
    check(booking, { 'booking accepted or refused with a reason': (r) => [201, 409, 422].includes(r.status) });
  }
  sleep(1);
}

// AVAILABILITY PROBE ONLY. It requests GET /api/v1/status with 2 virtual users for 10 seconds.
// It is NOT evidence of performance for any business flow; see app/load/k6-booking-flow.js and
// doc/content/qa/slo-and-load.md for the SLO checks.
import http from 'k6/http';
import { check } from 'k6';

export const options = {
  vus: 2,
  duration: '10s',
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<1000'] },
};

export default function () {
  const response = http.get(__ENV.BASE_URL || 'http://localhost:8080/api/v1/status');
  check(response, { 'status 200': (r) => r.status === 200 });
}

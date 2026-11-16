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

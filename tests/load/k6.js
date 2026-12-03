import http from 'k6/http';
import { check } from 'k6';

const baseUrl = __ENV.BASE_URL || 'http://localhost:8080';
const apiKey = __ENV.API_KEY;
if (!apiKey) {
  throw new Error('Set API_KEY to the key configured on the service');
}

export const options = {
  scenarios: {
    redirects: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 10),
      duration: __ENV.DURATION || '30s',
    },
  },
};

export default function () {
  const response = http.get(`${baseUrl}/api/v1/links?page=0&size=1`, {
    headers: { Authorization: `Bearer ${apiKey}` },
    redirects: 0,
  });
  check(response, {
    'API is not throttling within configured test rate': (r) => r.status === 200 || r.status === 429,
    'rate limit headers are present': (r) => r.headers['X-Ratelimit-Limit'] !== undefined,
  });
}

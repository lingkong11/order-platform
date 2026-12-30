import http from 'k6/http';
import { check, sleep } from 'k6';

// k6 压测脚本：并发下单
// 运行：k6 run -e BASE_URL=http://localhost:8080 scripts/k6-order.js
export const options = {
  scenarios: {
    create_order: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.DURATION || '30s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<800', 'p(99)<1500'],
  },
};

const BASE = __ENV.BASE_URL || 'http://localhost:8080';

export default function () {
  const payload = JSON.stringify({
    userId: __VU,
    items: [{ skuId: 1001, skuName: 'iPhone 16 128G', price: 599900, qty: 1 }],
  });
  const res = http.post(`${BASE}/api/orders`, payload, {
    headers: { 'Content-Type': 'application/json' },
  });
  check(res, {
    'order accepted': (r) => r.status === 200,
    'has orderNo': (r) => {
      try {
        return !!r.json('data.orderNo');
      } catch (e) {
        return false;
      }
    },
  });
  sleep(0.2);
}

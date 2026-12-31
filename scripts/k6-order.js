import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

// 阶梯加压：0 → 10 → 30 → 60 → 100 VU，观察吞吐/延迟拐点与 429 限流比例。
// 运行（需已启动 4 个服务，且本机装了 k6）：
//   k6 run -e BASE_URL=http://localhost:8080 scripts/k6-order.js
// 只跑冒烟：  k6 run -e BASE_URL=http://localhost:8080 -e SMOKE=1 scripts/k6-order.js
//
// 说明：下单接口在 QPS 超过 order.rate-limit.create-qps（默认 100）时返回 429 B_RATE_LIMITED，
// 这是**预期行为**而非失败 —— 所以用 expectedStatuses 把 429 也算作“预期状态”，
// 限流比例用 order_throttled 单独观察。

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const SMOKE = __ENV.SMOKE === '1';

http.setResponseCallback(http.expectedStatuses({ min: 200, max: 299 }, { min: 429, max: 429 }));

export const options = SMOKE
  ? {
      scenarios: {
        smoke: { executor: 'constant-vus', vus: 2, duration: '10s' },
      },
      thresholds: {
        http_req_failed: ['rate<0.01'],
      },
    }
  : {
      scenarios: {
        create_order_staircase: {
          executor: 'ramping-vus',
          startVUs: 0,
          stages: [
            { duration: '30s', target: 10 },
            { duration: '30s', target: 30 },
            { duration: '1m', target: 60 },
            { duration: '1m', target: 100 },
            { duration: '30s', target: 0 },
          ],
          gracefulRampDown: '10s',
        },
      },
      thresholds: {
        // 阈值：P95/P99 延迟与失败率（429 已通过 expectedStatuses 从 http_req_failed 中排除）
        http_req_duration: ['p(95)<800', 'p(99)<1500'],
        http_req_failed: ['rate<0.01'],
        checks: ['rate>0.99'],
        order_created: ['count>0'],
      },
    };

const orderCreated = new Counter('order_created');
const orderThrottled = new Counter('order_throttled');
const orderFailed = new Rate('order_failed');

function idemKey(vu, iter) {
  return `k6-${vu}-${iter}-${Math.random().toString(36).slice(2, 10)}`;
}

export default function () {
  const payload = JSON.stringify({
    userId: 1000 + __VU,
    items: [{ skuId: 1001, skuName: 'iPhone 16 128G', price: 599900, qty: 1 }],
  });
  const res = http.post(`${BASE}/api/orders`, payload, {
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': idemKey(__VU, __ITER),
      'X-Trace-Id': `k6-${__VU}-${__ITER}`,
    },
    tags: { api: 'create_order' },
  });

  check(res, {
    'status is 200 or 429': (r) => r.status === 200 || r.status === 429,
  });

  if (res.status === 200) {
    orderCreated.add(1);
    check(res, {
      'has orderNo': (r) => {
        try {
          return !!r.json('data.orderNo');
        } catch (e) {
          return false;
        }
      },
    });
  } else if (res.status === 429) {
    orderThrottled.add(1);
  } else {
    console.error(`unexpected status=${res.status} body=${res.body && res.body.substring(0, 200)}`);
  }
  // 非 200/429 计入业务失败率
  orderFailed.add(res.status !== 200 && res.status !== 429);

  sleep(0.2 + Math.random() * 0.2);
}

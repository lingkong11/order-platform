# Tasks

## 1. 依赖与配置

- [x] 1.1 三个服务加 actuator + prometheus registry；order-service 加 `sentinel-core`
- [x] 1.2 yml：management 暴露 prometheus、logging pattern 带 `%X{traceId:-}`、限流/指标配置

## 2. 限流

- [x] 2.1 `CreateOrderRateLimiter`（Sentinel FlowRule + SphU）；Controller 接入；`B_RATE_LIMITED` + 429
- [x] 2.2 `CreateOrderRateLimiterTest`、Controller 限流行为测试

## 3. 指标与 TraceId

- [x] 3.1 三服务 `TraceIdFilter`；order-service `TraceIdFeignInterceptor`；测试
- [x] 3.2 Controller 业务计数 + `GlobalExceptionHandler` 打 `biz.errors`；order-service `OutboxGauge`
- [x] 3.3 测试：`OrderControllerMetricsTest`、`OutboxGaugeTest`、`TraceIdFilterTest`、`TraceIdFeignInterceptorTest`

## 4. 压测与文档

- [x] 4.1 `scripts/k6-order.js` 阶梯加压 + 阈值；`OrderPathBenchmarkTest`（H2 路径 QPS/p50/p99）
- [x] 4.2 `docs/perf.md` 记录实测；`docs/cases/C13`、`C14`；DESIGN/README/architecture
- [x] 4.3 delta 合并（order-lifecycle + 新 platform/observability）、归档、全套测试绿
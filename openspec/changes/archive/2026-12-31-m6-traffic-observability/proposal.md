# Proposal

## Why

系统没有入口限流（下单接口可被瞬间打满）、没有运行指标（QPS/错误率/延迟/Outbox 积压只能靠看日志）、日志没有统一 traceId（跨服务排查靠猜）。M6 补齐可观测与流量治理的最小闭环，并给出可复现的压测方式。

## What Changes

- **限流**：order-service 下单接口接入 Sentinel（`sentinel-core`，进程内规则，无需 dashboard）：`order:create` QPS 阈值可配（`order.rate-limit.create-qps`，默认 100），被限流返回 `B_RATE_LIMITED`（HTTP 429）
- **指标**：三个服务接入 Actuator + Prometheus（`/actuator/prometheus`），暴露 `http.server.requests`；业务侧：`order.create`（result=created/idempotent_replay + 延迟 Timer）、`order.cancel`、`payment.callback`、`payment.refund`、`inventory.reserve`、`biz.errors{code}`（异常处理器统一打点）、`outbox.messages{status}`（pending/dead 积压）
- **TraceId**：`X-Trace-Id` 入口透传（无则生成），MDC 写入 `traceId`，日志 pattern 输出；Feign 自动携带 `X-Trace-Id`；MQ 链路暂不透传（文档说明）
- **压测**：`scripts/k6-order.js` 改为阶梯加压（stages）+ 阈值；新增进程内基准 `OrderPathBenchmarkTest`（H2 真实 SQL 路径，输出 QPS / p50 / p99，可一条命令复现）；`docs/perf.md` 记录实测数据与 k6 执行步骤

## Capabilities

### New Capabilities

- `platform/observability`：TraceId 透传、指标暴露与业务打点

### Modified Capabilities

- `order/order-lifecycle`：新增下单限流（429）

## Impact

- 依赖：三个服务加 `spring-boot-starter-actuator` + `micrometer-registry-prometheus`；order-service 加 `sentinel-core`
- 配置：`management.endpoints.web.exposure.include`、`logging.pattern.console`（含 `%X{traceId:-}`）、`order.rate-limit.create-qps`、`order.outbox.metrics-interval-ms`
- 行为：下单接口在超过 QPS 阈值时返回 429 `B_RATE_LIMITED`

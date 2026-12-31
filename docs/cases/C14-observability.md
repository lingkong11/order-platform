# C14 可观测性（TraceId + 业务指标）

## 场景（业务里发生了什么）

用户反馈「下单失败」，你去查日志：三个服务、每个服务每分钟几千行，order-service 的日志里有 `orderNo`，inventory-service 的日志里只有 `skuId`，payment-service 只有 `payNo`。你没法把一次请求在三个服务里的日志串起来。再往下：QPS 是多少？失败里有多少是库存不足、多少是限流？Outbox 里积压了多少条消息没人投递？全靠 `grep` 和猜。

## 问题（为什么会坏）

- **没有 request 维度关联**：跨服务只能靠时间戳「猜」；异步链路（Feign → inventory）断了就彻底断线；
- **只有日志没有指标**：日志是「事后抽样」，回答不了「错误率是不是在涨」「积压有多深」；
- **指标基数爆炸**：如果用 `userId`、`orderNo` 做标签，时间序列数量会随用户数爆炸，Prometheus 会被打挂；
- **业务错误和技术错误混在一起**：都算 500，分不清该告警还是该改代码。

## 方案对比

| 关注点 | 方案 | 结论 |
| --- | --- | --- |
| 链路关联 | ① 日志里打 orderNo 手动 grep ② MDC + `X-Trace-Id` 透传 ③ OpenTelemetry 全链路（Span + exporter + Collector） | ✅ ②：零基础设施依赖、日志里就能看；③ 生产级方案但需要 Collector/Jaeger，本项目作为扩展 |
| 指标采集 | ① 自己写计数落库 ② Micrometer + Actuator + Prometheus | ✅ ②：Spring Boot 自带 `http.server.requests`，业务指标一行代码 |
| 业务错误分类 | ① 都算 5xx ② 按 `code` 打 `biz.errors{code}` | ✅ ②：错误码是有限枚举，基数可控 |
| 积压观测 | ① 定时查 `count(*)` 打日志 ② Gauge 定时采集进指标 | ✅ ②：`outbox.messages{status=PENDING/DEAD}`，可直接配告警 |

## 实现

- **TraceId（三服务各一份 `adapter/trace/TraceIdFilter`）**：`OncePerRequestFilter`，`@Order(HIGHEST_PRECEDENCE)`；读请求头 `X-Trace-Id`，没有就生成 16 位随机串 → `MDC.put("traceId")` → 响应头回写同一个值 → `finally` 里 `MDC.remove`（线程池复用，不清理会串到下一个请求）。
  - 日志 pattern：`logging.pattern.console` 含 `%X{traceId:-}`，每行日志自动带 traceId。
  - 跨服务：`infrastructure/client/TraceIdFeignInterceptor`（Feign `RequestInterceptor`）把 MDC 的 traceId 写到下游的 `X-Trace-Id` 头；下游的 `TraceIdFilter` 读到后继续传。
  - **MQ 链路暂不透传**：RocketMQ 消息头 + 消费者拦截器可以做，但需要改动 common 的 Outbox 事件结构，留作扩展（`docs/architecture.md §4` 已注明）。
- **指标（Micrometer → `/actuator/prometheus`）**：
  - 三个服务 yml 暴露 `health,info,metrics,prometheus`，并加公共标签 `management.metrics.tags.application`；
  - 业务指标：`order.create{result=created|idempotent_replay|rate_limited}` + `order.create.latency`（Timer，按 result 分）、`order.cancel`、`payment.callback{result=status}`、`payment.refund`、`inventory.reserve{result=ok}`、`biz.errors{code}`（三个服务的 `GlobalExceptionHandler` 对 `BizException` 和 `SysException` 都打点）、`outbox.messages{status}`（`OutboxGauge`，每 `order.outbox.metrics-interval-ms=10000` 查一次 `selectCount` 写入 Gauge）；
  - 错误码是枚举、result 是常量集合 → 基数有界（这是选它们做标签的原因）。
- **异常 → HTTP 状态**：`B_RATE_LIMITED` → 429，其余业务错误 400，`SysException` → 500，`DuplicateKeyException` → 409。

## 验证

```bash
mvn -pl order-service -am test -Dtest=TraceIdFilterTest,TraceIdFeignInterceptorTest,OrderControllerTest,OutboxGaugeTest -Dsurefire.failIfNoSpecifiedTests=false
```

| 用例 | 结果 |
| --- | --- |
| 请求头带 `X-Trace-Id: trace-abc` → MDC 中 traceId=trace-abc、响应头回写、请求结束 MDC 被清理 | ✅ `TraceIdFilterTest` |
| 请求头缺失 → 生成非空 traceId，写 MDC 与响应头 | ✅ `TraceIdFilterTest` |
| MDC 有 traceId → Feign 下游请求头携带 `X-Trace-Id`；没有则不带头 | ✅ `TraceIdFeignInterceptorTest` |
| 下单成功 → `order.create{result=created}` = 1、`order.create.latency` Timer 记 1 次 | ✅ `OrderControllerTest.create_recordsMetrics` |
| 幂等重放 → `order.create{result=idempotent_replay}` = 1 | ✅ `OrderControllerTest.create_idempotentReplayRecorded` |
| 限流 → 只记 `rate_limited`，不出现 `created` | ✅ `OrderControllerTest.create_rateLimited` |
| Outbox 有 N 条 PENDING / M 条 DEAD → Gauge 数值等于 N / M | ✅ `OutboxGaugeTest`（H2 真实 count） |
| `/actuator/prometheus` 真实输出与 Grafana 截图 | ⏳ 需要启动完整服务（Docker），本机未执行 |
| Sentry/Prometheus 告警规则 | ⏳ 未接入（交付边界） |

## 边界（不适用的场景、代价）

- **TraceId 不等项目级全链路追踪**：没有 Span、没有父子关系、没有耗时分解；只能回答「同一个请求的日志在哪」，回答不了「这 800ms 花在哪个 SQL 上」（需要 OpenTelemetry + 慢 SQL 日志）。
- TraceId 由客户端传入时**未做格式校验**（只 trim），恶意超长值会进日志/响应头；生产应限制字符集与长度，或入口强制覆盖为新生成的 ID。
- MQ 异步链路（Outbox → RocketMQ → 消费者）目前带不上 traceId：异步排查只能靠 `orderNo` / `messageId`。
- `OutboxGauge` 每 10s 一次 `count(*)`：`t_outbox` 很大时这个 count 会慢（需要归档/清理已发送记录，见 C12/M7）。
- 指标**只暴露不告警**：没有 Alertmanager 规则，`DEAD` 积压、限流比例、错误率都没有阈值通知。
- `biz.errors{code}` 的标签来自异常码，若是 `SysException` 用了动态消息会增大基数——本项目 `code` 是枚举常量，安全。

## 思考题

1. 为什么 MDC 必须在 `finally` 里清理？Tomcat 线程池复用线程时不清会发生什么？
2. 如果把 `orderNo` 作为指标标签，会有什么后果？什么字段适合做标签、什么字段只适合进日志？
3. 怎么把 traceId 透传到 RocketMQ 消息里并在消费端恢复 MDC？需要改哪几个类？
4. TraceId 由客户端传进来，如果客户端一直传同一个值会怎样？应该信任它吗？

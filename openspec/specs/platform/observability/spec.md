# 可观测性 Specification

## Purpose

跨服务请求的日志关联、运行指标暴露与业务打点：每个请求有可追踪的 TraceId，关键业务动作与错误有可聚合的指标。

## Requirements

### Requirement: TraceId 透传

系统 SHALL 在每个 HTTP 请求入口读取 `X-Trace-Id` 请求头（缺失时生成），放入日志 MDC（key=`traceId`）并在响应头回写同一值；请求结束后 SHALL 清理 MDC；order-service 调用 inventory-service 的 Feign 请求 SHALL 携带当前 `X-Trace-Id`。

#### Scenario: 请求头带 TraceId

- GIVEN 请求头 `X-Trace-Id: trace-abc`
- WHEN 请求进入服务
- THEN 处理期间 MDC 中 `traceId=trace-abc`
- AND 响应头 `X-Trace-Id` 返回 `trace-abc`
- AND 请求结束后 MDC 被清理

#### Scenario: 请求头缺失

- GIVEN 请求未带 `X-Trace-Id`
- WHEN 请求进入服务
- THEN 生成非空 TraceId 并写入 MDC 与响应头

#### Scenario: Feign 透传

- GIVEN MDC 中 `traceId=t1`
- WHEN order-service 发起 Feign 调用
- THEN 下游请求头带 `X-Trace-Id: t1`

### Requirement: 指标暴露与业务打点

系统 SHALL 暴露 `/actuator/prometheus`（Micrometer）；业务侧 SHALL 记录以下指标：`order.create`（标签 result=created/idempotent_replay/rate_limited）、`order.cancel`、`payment.callback`（标签 result=支付单状态）、`payment.refund`、`inventory.reserve`（标签 result=ok）、`biz.errors{code}`（业务与技术异常的码）、`outbox.messages{status}`（各状态的记录数）。

#### Scenario: 下单成功计数

- GIVEN 下单接口被调用成功
- WHEN 查询指标
- THEN `order_create_total{result="created"}` 计数 +1

#### Scenario: 业务异常计数

- GIVEN 下单因库存不足返回 `B_STOCK_INSUFFICIENT`
- WHEN 查询指标
- THEN `biz_errors_total{code="B_STOCK_INSUFFICIENT"}` 计数 +1

#### Scenario: Outbox 积压指标

- GIVEN outbox 中有 3 条 PENDING、1 条 DEAD
- WHEN 采集 outbox 指标
- THEN `outbox_messages{status="PENDING"}` 为 3、`outbox_messages{status="DEAD"}` 为 1

#### Scenario: 限流计数与 created 分离

- GIVEN 下单请求被限流
- WHEN 查询指标
- THEN `order_create_total{result="rate_limited"}` +1
- AND `order_create_total{result="created"}` 不增加

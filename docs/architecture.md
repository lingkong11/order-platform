# 架构设计 · order-platform

## 1. 系统总览

```mermaid
flowchart LR
    Client[Client / curl] -->|HTTP :8080| GW[gateway]

    GW -->|lb://order-service| OS[order-service :8081]
    GW -->|lb://inventory-service| IS[inventory-service :8082]
    GW -->|lb://payment-service| PS[payment-service :8083]

    OS -->|OpenFeign: reserve / confirm / release| IS
    OS -->|延迟消息 ORDER_TIMEOUT_CHECK / 消费 ORDER_PAID| MQ[(RocketMQ)]
    OS -->|outbox relay| MQ
    PS -->|outbox relay: ORDER_PAID| MQ

    OS --> DB[(MySQL 8)]
    IS --> DB
    PS --> DB
    IS --> Redis[(Redis 7)]

    OS -. 注册/发现 .-> Nacos[(Nacos)]
    IS -. 注册/发现 .-> Nacos
    PS -. 注册/发现 .-> Nacos
    GW -. 注册/发现 .-> Nacos
```

| 服务 | 端口 | 职责 |
| --- | --- | --- |
| `gateway` | 8080 | 统一入口、路由（按路径转发到服务）、注入 `X-Request-Id` 链路标识 |
| `order-service` | 8081 | 订单创建（幂等）、状态机、超时关单、支付事件消费、Outbox 投递 |
| `inventory-service` | 8082 | 库存预扣 / 确认 / 释放 / 回补；Redis Lua + DB 条件更新（支持热点分桶）+ 定时对账 |
| `payment-service` | 8083 | 支付单、回调（mock 渠道）、通过 Outbox 发布 `ORDER_PAID` |
| `common` | — | 公共 DTO / 枚举 / 错误码 / Snowflake / Outbox 与消费幂等基础设施 |

## 2. 数据模型

```
t_order            订单主表      PK id, UK order_no, KEY (user_id, created_at DESC), KEY (status, expire_at), original_amount/discount_amount/user_coupon_id 价格快照, refunded_amount 累计已退
t_order_item       订单明细      PK id, KEY order_no, discount_amount 行分摊优惠
t_user_coupon      用户优惠券    PK id, KEY (user_id, status), KEY used_order_no（UNUSED/USED + used_order_no + expire_at）
t_coupon           优惠券模板    PK coupon_id
t_stock            库存          PK sku_id, bucket_count（0=单行模式，>0=分桶模式）
t_stock_bucket     库存分桶      PK (sku_id, bucket_no), available_stock
t_reconcile_diff   对账差异      PK id, UK (biz_type, biz_id), status OPEN/RESOLVED
t_stock_reservation 预扣流水     PK id, UK (order_no, sku_id), KEY status
t_payment          支付单        PK id, UK pay_no, KEY order_no, refunded_amount 累计已退
t_refund           退款单        PK id, UK refund_no, UK (pay_no, idem_key), KEY order_no
t_outbox           本地消息表    PK id, UK message_id, KEY (status, next_retry_at)
t_consumed_message 消费幂等表    PK message_id
t_idempotent       幂等记录表    PK idem_key
t_order_status_log 状态流水      PK id, KEY (order_no, created_at)
```

金额统一使用 `BIGINT` 存「分」，避免浮点误差；主键使用 Snowflake ID（趋势递增，利于 InnoDB 顺序写入）。

## 3. 核心流程

### 3.1 下单（幂等 + 预扣库存 + 写 Outbox）

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant O as order-service
    participant I as inventory-service
    participant D as MySQL
    participant M as RocketMQ

    C->>O: POST /api/orders<br/>Header: Idempotency-Key
    O->>D: SELECT t_idempotent WHERE idem_key=?
    alt 命中且已有 resultRef
        O-->>C: 返回已存在订单（200）
    end
    O->>D: INSERT t_order(CREATED) + t_order_item
    O->>I: Feign POST /api/inventory/reserve
    I->>I: Redis Lua 预扣 stock:{skuId}（不足则 0）
    I->>D: UPDATE t_stock SET available_stock=available_stock-?<br/>WHERE sku_id=? AND available_stock>=?
    I->>D: INSERT t_stock_reservation(RESERVED)  ← UK(order_no, sku_id)
    I-->>O: Result.OK
    O->>D: UPDATE t_order SET status=PENDING_PAYMENT WHERE status=CREATED
    O->>D: INSERT t_outbox(ORDER_CREATED)
    O->>D: INSERT t_idempotent(idem_key, orderNo)  ← 并发重复请求在此被唯一索引拦下
    O-->>C: 200 {orderNo, status=PENDING_PAYMENT, expireAt}
    Note over O,M: 事务提交后（afterCommit）
    O->>M: syncSendDelayTimeSeconds(ORDER_TIMEOUT_CHECK, orderNo, expireMinutes*60)
```

要点：

- **幂等**：`t_idempotent` 主键 + 「先查后插」；并发重复请求会在插入 `t_idempotent` 时触发唯一键冲突 → 事务回滚 → Controller 捕获 `DuplicateKeyException` 后按 key 重查并返回首个请求创建的订单。
- **失败补偿**：预扣成功后若后续步骤失败（如幂等冲突 / DB 异常），在 catch 中调用 `inventory.release(orderNo)` 释放预扣，Redis 与 DB 的扣减都会回补。
- **超时消息失败不影响下单**：延迟消息发送失败仅记录告警，由 `OrderTimeoutScanner` 定时扫表兜底。

### 3.2 超时关单

```mermaid
sequenceDiagram
    autonumber
    participant M as RocketMQ
    participant O as order-service
    participant D as MySQL
    participant I as inventory-service

    M->>O: ORDER_TIMEOUT_CHECK(orderNo)（延迟消息）
    O->>D: SELECT t_consumed_message WHERE message_id='timeout:'+orderNo
    alt 已消费
        O-->>M: 跳过（消费幂等）
    end
    O->>D: SELECT t_order WHERE order_no=?
    alt status != PENDING_PAYMENT（已支付/已取消）
        O->>D: INSERT t_consumed_message
    else PENDING_PAYMENT
        O->>D: UPDATE t_order SET status=CANCELLED WHERE status=PENDING_PAYMENT
        O->>I: Feign release(orderNo)  → RESERVED→RELEASED，回补 Redis+DB 库存
        O->>D: INSERT t_outbox(ORDER_CANCELLED, reason=TIMEOUT)
        O->>D: INSERT t_consumed_message
    end
```

兜底：`OrderTimeoutScanner` 每 10s 扫描 `status='PENDING_PAYMENT' AND expire_at < now()` 的订单（走 `idx_status_expire`），复用同一个 `handleTimeout` 幂等逻辑，因此延迟消息丢失也不会漏关单。

### 3.3 支付回调（事件驱动 + 消费幂等）

```mermaid
sequenceDiagram
    autonumber
    participant C as Client / 支付渠道
    participant P as payment-service
    participant D as MySQL
    participant M as RocketMQ
    participant O as order-service
    participant I as inventory-service

    C->>P: POST /api/payments
    P->>D: INSERT t_payment(INIT)
    P-->>C: {payNo}

    C->>P: POST /api/payments/{payNo}/callback {amount, success, timestamp, sign}
    P->>P: 时间窗校验 + HMAC-SHA256 验签，amount 必须等于支付单金额
    P->>D: SELECT t_payment ... （非 INIT 直接返回 → 幂等）
    P->>D: UPDATE t_payment SET status=SUCCESS WHERE status=INIT
    P->>D: INSERT t_outbox(ORDER_PAID{messageId, orderNo, payNo, amount})
    P-->>C: {status: SUCCESS}

    D-->>M: OutboxRelay → syncSend
    M->>O: ORDER_PAID 消息
    O->>D: SELECT t_consumed_message WHERE message_id=?（重复则跳过）
    O->>D: UPDATE t_order SET status=PAID WHERE status=PENDING_PAYMENT
    O->>I: Feign confirm(orderNo) → RESERVED→CONFIRMED
    O->>D: INSERT t_outbox(ORDER_PAID_CONFIRMED)
    O->>D: INSERT t_consumed_message
```

乱序 / 竞争保护：状态推进全部用 **条件更新**（`WHERE status = 期望状态`），更新影响行数为 1 才继续；若支付与超时同时发生，只有其中一个能成功，另一个更新 0 行后跳过（不会出现「已取消又被支付成功」或重复确认库存）。

## 4. 可靠性设计

| 问题 | 方案 |
| --- | --- |
| 重复提交下单 | `Idempotency-Key` → `t_idempotent` 主键唯一约束；冲突后重查返回同一订单 |
| 低价/超卖 | Redis Lua 原子预扣 + DB `UPDATE ... WHERE available_stock >= ?` 双保险；`t_stock_reservation` 唯一键防同单重复预扣 |
| DB 提交成功但消息丢失 | Transactional Outbox：业务与 `t_outbox` 同事务写入，`OutboxRelay` 异步投递 |
| 消息投递失败 | 指数退避重试（5s × 2^(n-1)），超过 `max-retry`（默认 5）标 `DEAD` 并打 ERROR 日志 |
| 消息重复消费 | `t_consumed_message` 主键去重；业务侧再叠加状态条件更新兜底 |
| 延迟消息丢失 | `OrderTimeoutScanner` 每 10s 扫过期订单兜底 |
| 支付 / 超时并发 | 状态机条件更新（CAS），只有一个分支生效 |
| 部分预扣失败 | `InventoryService.reserve` 逐 SKU 预扣，失败时回补此前已扣的 Redis 与 DB |
| 热点库存行锁 | `bucket_count > 0` 时按 `hash(orderNo) % N` 选起始桶并顺序探测，单桶行锁；释放/退款回原桶（记录在 `t_stock_reservation.bucket_no`） |
| Redis 与 DB 库存漂移 | `StockReconcileJob` 定时比对 DB（权威，分桶取桶之和）与 `stock:{sku}`，差异写 `t_reconcile_diff`（OPEN → RESOLVED），`GET /api/inventory/reconcile-diffs` 可查 |
| 伪造 / 重放 / 金额篡改回调 | HMAC-SHA256 验签（常量时间比较）+ ±300s 时间窗 + 回调金额 = 支付单金额；order 消费时再校验 = 订单应付金额 |
| 并发超额退款 | `t_payment.refunded_amount` 条件更新（`refunded_amount + ? <= amount`）；`uk(pay_no, idem_key)` 幂等键兜底重复提交 |
| 退款后库存 | 全额退款且未发货：`inventory.restock`（`CONFIRMED → RELEASED` 回补 DB + Redis）；部分退款不回补 |
| 优惠券并发使用 | `t_user_coupon` 条件更新 `WHERE status='UNUSED'` 核销（`USED → UNUSED` 退券）；订单保存价格快照（原价/优惠/应付/行分摊） |
| 入口流量突增 | Sentinel 进程内 QPS 限流（`order:create`，`order.rate-limit.create-qps` 默认 100），超限快速失败 `B_RATE_LIMITED` → HTTP 429；限流在 Controller 第一行，先于幂等键与库存 |
| 跨服务排查 | `X-Trace-Id` 入口读取/生成 → MDC(`traceId`) → 响应头回写；`TraceIdFeignInterceptor` 透传下游；日志 pattern 带 `%X{traceId:-}`（MQ 链路暂不透传） |
| 运行指标 | Micrometer + `/actuator/prometheus`：`order.create{result}`、`order.create.latency`、`order.cancel`、`payment.callback`、`payment.refund`、`inventory.reserve`、`biz.errors{code}`、`outbox.messages{status}` |
| 深分页 | `GET /api/orders/cursor`：`(created_at, id) < (?, ?)` seek，走 `idx_user_created (user_id, created_at DESC, id DESC)`；游标 `base64url(epochMilli:id)` |
| 热表膨胀 | `OrderArchiveJob` 把终态（COMPLETED/CANCELLED/REFUNDED）且 `updated_at < now - 90d` 的订单按批（500）同事务搬到 `t_order_archive` / `t_order_item_archive` |
| 分片路由 | `ShardRouter`：`floorMod(userId, 64)`，订单号 `O<两位分片>-<雪花ID>` 内嵌分片位（点查零广播）；真实分库数据源见 `docs/sharding.md`（扩展） |

## 5. 状态机

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PENDING_PAYMENT: 库存预扣成功
    CREATED --> CANCELLED: 用户取消
    PENDING_PAYMENT --> PAID: 支付成功（ORDER_PAID）
    PENDING_PAYMENT --> CANCELLED: 超时 / 用户取消
    PAID --> SHIPPED
    PAID --> REFUNDED: 全额退款（ORDER_REFUNDED）
    SHIPPED --> COMPLETED
    COMPLETED --> [*]
    CANCELLED --> [*]
    REFUNDED --> [*]
```

`OrderStatus#canTransitionTo` 定义合法迁移，测试覆盖「已支付不可取消」「不可跳过支付」。

## 6. 设计决策（ADR 摘要）

| 决策 | 选择 | 理由 |
| --- | --- | --- |
| 幂等去重介质 | DB 唯一索引（非 Redis SETNX） | 强一致，不存在锁过期/丢失问题；Redis 可作前置缓存但非必需 |
| 库存扣减 | Redis Lua 预扣 + DB 条件更新 | 降低数据库行锁争用；DB 始终是最终事实来源，Redis 不可用时自动降级 |
| 服务间同步调用 | OpenFeign（order → inventory） | 下单需要即时失败（库存不足立即返回 400）；超时释放等可异步的场景用 MQ |
| 消息发布 | Outbox + Relay | 避免「事务提交后发消息失败」导致的状态不一致 |
| 超时关单 | 延迟消息 + 定时扫描双保险 | 消息可能丢失；扫描走索引，代价可控 |
| 支付与订单服务解耦 | 支付成功发 `ORDER_PAID` 事件 | payment-service 不依赖 order-service 的接口，异步削峰 |

## 7. 包结构（三个服务统一 COLA 风格分层）

规范见 `docs/COLA-SPEC.md`；2026-12-30 三个服务均已按 `adapter / app / domain / infrastructure` 重构：

```
com.lion.orderplatform.order
├── adapter/        controller（OrderController / GlobalExceptionHandler）· mq（OrderPaidConsumer / OrderTimeoutConsumer）· job（OrderTimeoutJob / OrderArchiveJob）· trace / ratelimit
├── app/            OrderServiceI + impl（薄壳）
│   ├── dto/        CreateOrderCmd / CancelOrderCmd / GetOrderQry / ListOrdersQry / OrderDTO / OrderAssembler
│   └── executor/   command：CreateOrderCmdExe / CancelOrderCmdExe / HandleOrderTimeoutCmdExe / HandleOrderPaidCmdExe / HandleOrderRefundedCmdExe / ArchiveOrdersCmdExe
│                   query：  GetOrderQryExe / ListOrdersQryExe / ListOrdersCursorQryExe / FindOrderByIdempotencyKeyQryExe / ExpiredOrdersQryExe
├── domain/         order：Order 聚合 / OrderItem / Money / PriceCalculator / ShardRouter；gateway：OrderGateway / OrderArchiveGateway / InventoryGateway / IdempotencyGateway / ProcessedMessageGateway / UserCouponGateway
└── infrastructure/ persistence（OrderDO / 归档 Mapper / Converter / GatewayImpl）· client（InventoryFeignClient / InventoryGatewayImpl / TraceIdFeignInterceptor）· mq（OutboxRelay / OutboxGauge）
```

依赖方向：`adapter → app → domain ← infrastructure`。`ArchitectureTest`（ArchUnit）守住该规则与 Executor 命名。
`inventory-service`（`com.lion.orderplatform.inventory`）：

```
adapter/controller（InventoryController / GlobalExceptionHandler）
app/            InventoryServiceI + impl · dto（ReserveStockCmd / StockDTO）· executor（ReserveStockCmdExe / ConfirmStockCmdExe / ReleaseStockCmdExe / GetStockQryExe）
domain/         stock（Stock / StockReservation / StockDeductOutcome）· gateway（StockGateway / StockReservationGateway / StockCacheGateway）
infrastructure/ persistence（StockDO / StockReservationDO / Mapper / GatewayImpl）· cache（RedisStockCacheGatewayImpl，Lua 预扣与回补）
```

`payment-service`（`com.lion.orderplatform.payment`）：

```
adapter/controller（PaymentController / GlobalExceptionHandler）
app/            PaymentServiceI + impl · dto（CreatePaymentCmd / PaymentCallbackCmd / PaymentDTO / PaymentAssembler）
                executor（CreatePaymentCmdExe / PaymentCallbackCmdExe / GetPaymentQryExe / ListPaymentsByOrderQryExe）
domain/         payment（Payment 聚合）· gateway（PaymentGateway）
infrastructure/ persistence（PaymentDO / PaymentMapper / PaymentConverter / PaymentGatewayImpl）· mq（OutboxRelay）
```

依赖方向：`adapter → app → domain ← infrastructure`。三个服务各有一个 `ArchitectureTest`（ArchUnit，共 18 条规则）守住分层与 Executor 命名。

## 8. 流量治理与可观测（M6）

```
客户端 ──X-Trace-Id──► Gateway ──► order-service ──Feign(X-Trace-Id)──► inventory-service
                                     │  TraceIdFilter → MDC → 日志 %X{traceId}
                                     │  CreateOrderRateLimiter (Sentinel, resource=order:create, QPS 100)
                                     │  MeterRegistry: order.create{result=created|idempotent_replay|rate_limited}
                                     └─ /actuator/prometheus  (order_create_total / biz_errors_total / outbox_messages)
```

- **限流**：`CreateOrderRateLimiter` 用 Sentinel `FlowRuleManager` 注册 QPS 规则；`SphU.entry` 被 `BlockException` 拒绝 → `B_RATE_LIMITED` → 429。规则按资源名合并注册（`loadRules` 是整体替换）。
- **指标**：Controller 业务计数 + 延迟 Timer；三服务 `GlobalExceptionHandler` 对 `BizException` / `SysException` 打 `biz.errors{code}`；`OutboxGauge` 每 10s 采集 `outbox.messages{status}`。
- **TraceId**：HTTP 入口（Servlet Filter）与 Feign 出口（RequestInterceptor）两处；`finally` 清理 MDC。MQ 异步链路未透传（需扩 message header + 消费者拦截器）。
- **基准**：`OrderPathBenchmarkTest`（H2 真实 SQL + 事务，进程内）给出可复现实测 QPS/分位，数据见 `docs/perf.md §4.1`；k6 阶梯脚本见 `scripts/k6-order.js`。
- 详见 `docs/cases/C13-rate-limit-sentinel.md`、`docs/cases/C14-observability.md`。
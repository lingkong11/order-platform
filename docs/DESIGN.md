# 电商下单经典场景 · 学习型设计蓝图

> 定位：order-platform 不是「能跑通下单的 demo」，而是一本**可运行、可验证、可对比**的电商订单域教材。
> 每个机制都对应：**真实场景 → 经典问题 → 方案对比 → 实现 → 可复现的验证 → 边界**。

---

## 0. 学习原则

> 变更管理采用 **SDD（OpenSpec）**：系统当前行为契约在 `openspec/specs/`，每次变更的提案/设计/任务在 `openspec/changes/`，规范见 [SDD.md](SDD.md)。`AGENTS.md` 是给任何 AI 工具的总入口。

1. **场景驱动**：先讲清楚业务里发生过什么（超卖、重复下单、支付回调乱序、消息丢失…），再谈技术。
2. **方案对比**：每个点至少给 2 个候选方案，写清「选了 A、不选 B 的原因」以及 A 的代价。
3. **证据优先**：每个机制配一个可复现实验（单测 / 并发测试 / k6 压测 / 故障注入），结论用数据说话。
4. **边界诚实**：写清方案不适用的场景（例：单机 Redis Lua 扣减不能跨分片）。
5. **文档即教材**：代码注释 + `docs/cases/Cxx-*.md` 案例卡 + ADR 决策记录。

---

## 1. 现状基线（2026-12-31）

| 维度 | 已有 |
| --- | --- |
| 服务 | `gateway:8080` · `order-service:8081` · `inventory-service:8082` · `payment-service:8083` · `common` |
| 数据表（15） | `t_order` `t_order_item` `t_order_archive` `t_order_item_archive` `t_stock` `t_stock_bucket` `t_stock_reservation` `t_payment` `t_refund` `t_outbox` `t_consumed_message` `t_idempotent` `t_order_status_log` `t_user_coupon` `t_reconcile_diff` |
| 已有机制 | 幂等下单（`t_idempotent`）· Redis Lua 预扣 + DB 条件更新 + 热点分桶 + 对账 · 超时关单（延迟消息 + 扫描兜底）· Outbox + 消费幂等 · CAS 状态机 · 指数退避重试/DEAD · 部分预扣失败回滚 · 回调验签/金额校验/退款 · 价格计算与优惠券 · Sentinel 限流 · Micrometer 指标 · TraceId 透传 · 游标分页 · 订单归档 · 分片路由（单号内嵌分片位） |
| 接口 | `POST /api/orders`、`POST /api/orders/price-preview`、`GET /api/orders/{orderNo}`、`POST /api/orders/{orderNo}/cancel`、`GET /api/orders/{orderNo}/status-logs`、`GET /api/orders/cursor`；`/api/inventory/{reserve,confirm,release,restock,{skuId},reconcile-diffs}`；`/api/payments`、`/api/payments/{payNo}/callback`、`/api/payments/{payNo}/refunds`；`/actuator/prometheus` |
| 测试 | 238 个测试（含 18 条 ArchUnit 架构规则、并发/故障注入用例；`mvn test` 全绿） |
| 文档 | `README.md` · `docs/architecture.md`（时序/可靠性/ADR）· `docs/perf.md`（含进程内基准实测）· `docs/sharding.md` · `docs/cases/C1–C14` |

> 缺口见 [§8 现状差距](#8-现状差距-gap-analysis)。

---

## 2. 场景地图（学习大纲）

16 个场景分 4 篇。状态：✅ 已有 · 🟡 已有雏形/待补强 · ⬜ 待做

### 基础篇 · 下单主链路

| # | 场景 | 经典问题 | 关键技术 | 状态 |
| --- | --- | --- | --- | --- |
| S1 | 正常下单全链路 | 订单、库存、支付三个域怎么协作 | 聚合划分、同步/异步边界、状态机 | ✅ |
| S2 | 幂等下单 | 用户重复点击、超时重试、网关重放 | 幂等键 + DB 唯一索引、并发冲突处理 | ✅ |
| S3 | 库存扣减与防超卖 | 并发扣减、Redis 与 DB 双写不一致 | Redis Lua、条件更新、预扣流水、热点分桶 | ✅ |
| S4 | 超时未支付自动关单 | 延迟消息丢失怎么办 | RocketMQ 延迟消息 + 扫表兜底 | ✅ |
| S5 | 支付回调 | 重复回调、乱序回调、伪造回调 | 幂等、CAS、验签、金额校验 | ✅ |
| S6 | 取消订单与库存回补 | 取消与支付并发、回补重复 | 状态机 + CAS + 幂等释放 | ✅ |

### 进阶篇 · 一致性与可靠性

| # | 场景 | 经典问题 | 关键技术 | 状态 |
| --- | --- | --- | --- | --- |
| S7 | 分布式事务 | 订单成功、库存失败（或反过来） | 本地消息表 + 补偿；对比 XA/TCC/Saga | ✅ |
| S8 | 消息可靠性 | 丢消息、重复消费、堆积、乱序 | Outbox、`t_consumed_message`、重试退避、死信、顺序消息 | ✅ |
| S9 | 对账与数据修复 | Redis 与 DB 库存不一致、支付渠道对账 | 定时对账任务、差异表、人工修复入口 | ✅（库存对账 + 差异表） |
| S10 | 状态机与业务流水 | 状态混乱、排查无据可查 | 状态流水表、状态迁移校验、审计 | ✅ |

### 业务篇 · 真实电商复杂度

| # | 场景 | 经典问题 | 关键技术 | 状态 |
| --- | --- | --- | --- | --- |
| S11 | 价格计算与优惠 | 试算与结算价格不一致、优惠叠加、分摊 | 价格快照、试算/结算分离、优惠并行计算、金额分摊 | ✅ |
| S12 | 退款与售后 | 部分退款、重复退款、退款后库存回补 | 退款单、幂等、状态机、金额校验 | ✅ |
| S13 | 履约 | 发货、确认收货、超时自动确认 | 状态推进、定时任务、履约流水 | 🟡（状态有，接口无） |

### 架构篇 · 规模化与稳定性

| # | 场景 | 经典问题 | 关键技术 | 状态 |
| --- | --- | --- | --- | --- |
| S14 | 大促流量治理 | 热点 SKU 打满 DB、突发流量雪崩 | 库存分桶、Sentinel 限流、缓存、队列削峰 | 🟡（分桶 + 限流已做；缓存/降级/削峰留作扩展） |
| S15 | 可观测性 | 出问题不知道卡在哪 | TraceId 透传、Micrometer 指标、结构化日志 | 🟡（TraceId + 指标已做；告警规则/OTel 留作扩展） |
| S16 | 数据规模 | 单表千万行、深分页、订单归档 | 分库分表路由、游标分页、冷热分离、归档 | ✅（游标分页 + 归档 + 路由最小实现；真实分片数据源留作扩展） |

---

## 3. 领域模型与架构

### 3.1 限界上下文与聚合

```mermaid
flowchart LR
    subgraph 订单域
      O[Order 聚合根<br/>OrderItem / Money / OrderStatus]
    end
    subgraph 库存域
      I[Stock 聚合<br/>StockReservation 预扣单]
    end
    subgraph 支付域
      P[Payment 聚合<br/>Refund 退款单]
    end
    O -->|订单已创建/已支付/已取消 事件| I
    P -->|支付成功/退款 事件| O
    O -->|同步：预扣/确认/释放| I
```

- **聚合内强一致（一个本地事务）**：`t_order` + `t_order_item` + `t_order_status_log`（规划）同事务写入。
- **聚合间最终一致**：跨服务通过 Outbox + MQ；需要「立即知道结果」的调用才走同步 Feign（如预扣失败要立刻告知用户）。
- **值对象**：`Money`（分，Long）、`OrderStatus`（状态机，`canTransitionTo`）、`OrderNo`（业务编号）。
- **领域事件**：`OrderCreated`、`OrderPaid`、`OrderCancelled`、`OrderShipped`、`OrderCompleted`、`Refunded`。

### 3.2 服务间通信选型矩阵

| 场景 | 选择 | 为什么 |
| --- | --- | --- |
| 下单时预扣库存 | 同步 Feign（失败即返回） | 用户要立刻知道「库存不足」，不能异步 |
| 支付成功通知订单 | 异步 MQ（Outbox） | 削峰、解耦、允许重试 |
| 超时关单 | MQ 延迟消息 + 定时扫描兜底 | 消息可能丢，兜底保证最终关闭 |
| 库存确认/释放 | 异步 MQ（规划）或同步 + 重试 | 目前同步，需要补重试与幂等（见 §5 案例） |

### 3.3 分层约定

```
controller   →  仅参数校验、调用 application service、返回 DTO
service.impl →  应用服务：编排用例、开事务、发事件（不写业务规则细节）
domain       →  领域模型、状态机、金额计算（纯 Java，无 Spring 依赖）
mapper/infra →  MyBatis、Redis、MQ 适配
```

---

## 4. 数据模型设计

### 4.1 现有表

```
t_order              订单主表   PK id, UK order_no, KEY(user_id, created_at DESC), KEY(status, expire_at)
t_order_item         订单明细   PK id, KEY order_no      ← 商品名/单价/规格 为下单时快照
t_stock              库存       PK sku_id               available_stock / total_stock
t_stock_reservation  预扣流水   PK id, UK(order_no, sku_id), KEY status
t_payment            支付单     PK id, UK pay_no, KEY order_no
t_outbox             本地消息表 PK id, UK message_id, KEY(status, next_retry_at)
t_consumed_message   消费幂等表 PK message_id
t_idempotent         幂等记录表 PK idem_key
t_order_status_log   状态流水   PK id, KEY(order_no, created_at)   ← 每次状态迁移一行
t_refund             退款单     PK id, UK refund_no, UK(pay_no, idem_key)  ← 部分退款/幂等
t_stock_bucket       库存分桶   PK(sku_id, bucket_no)   ← 热点 SKU 分桶
t_reconcile_diff    对账差异   PK id, UK(biz_type, biz_id)  ← OPEN / RESOLVED
t_user_coupon        用户优惠券 PK id, KEY(user_id, status)  ← CAS 核销 / 取消退券
t_order_archive      订单归档   PK id, UK order_no        ← 终态且超保留期（默认 90 天）
t_order_item_archive 明细归档   PK id, KEY order_no
```

### 4.2 规划新增表

暂无（路线图 M1–M7 内提到的表都已落地）。后续扩展方向：`t_order_shard_x`（真实分片表）、`t_order_status_log_archive`、`t_outbox_archive`。

### 4.3 设计规范（每条都对应一个案例）

| 规范 | 原因 | 案例 |
| --- | --- | --- |
| 金额用 `BIGINT` 存「分」 | 避免浮点误差，所有计算可对账 | C11 |
| 主键 Snowflake ID | 趋势递增利于 InnoDB 顺序写入；不暴露数据量 | C12 |
| 订单号 = 业务前缀 + 日期 + 用户分片位 + 序列 | 可从单号直接路由到分片（S16） | C12 |
| 下单时把商品名/单价写入明细（快照） | 商品改价/改名不影响历史订单 | C11 |
| 唯一索引做最后防线 | 幂等/防重不靠应用判断 | C1 |
| 状态推进用条件更新 `WHERE status=?` | 并发下的 CAS，天然防重入 | C5 |
| 少用 `SELECT *`，按索引设计查询 | 见 `docs/perf.md` | — |

---

## 5. 关键案例（经典问题 → 方案对比 → 实现 → 验证）

> 每个案例后续在 `docs/cases/Cxx-*.md` 展开为独立文档；此处是设计要点。

### C1 幂等下单

- **问题**：用户重复点击、客户端超时重试、网关重试 → 同一请求创建多笔订单。
- **方案对比**

  | 方案 | 优点 | 缺点 | 结论 |
  | --- | --- | --- | --- |
  | Redis `SETNX` 幂等键 | 快、TTL 自动过期 | 宕机/过期丢键；Redis 与 DB 双写不一致 | 只适合做前置快速拦截 |
  | DB 唯一索引 `t_idempotent` | 强一致，不依赖外部组件 | 冲突时事务回滚、需处理 `DuplicateKeyException` | ✅ 主方案 |
  | 业务唯一键（如 `order_no` 预生成） | 无需额外表 | 无法覆盖「同一请求不同请求体」的校验 | 辅助 |
- **实现**：`Idempotency-Key` 入参 → 查 `t_idempotent`：命中且有 `resultRef` 直接返回；未命中则插入（PK 冲突 = 并发重复请求）→ Controller 捕获 `DuplicateKeyException` 后按 key 重查返回首单结果。
- **验证**：✅ 实测（`CreateOrderIdempotencyConcurrencyTest`，H2 + 真实事务）：同 key 32 线程并发 → 只生成 1 单、成功响应同一订单号、失败者补偿释放库存；不同 key 8 线程 → 8 单。详见 `docs/cases/C1-idempotent-order.md`。

### C2 库存扣减与防超卖

- **问题**：并发扣减导致超卖；Redis 与 DB 库存不一致。
- **方案对比**

  | 方案 | 说明 | 代价 |
  | --- | --- | --- |
  | 纯 DB 条件更新 `UPDATE ... WHERE available_stock >= ?` | 简单正确 | 热点行锁竞争大 |
  | 纯 Redis 扣减 | 性能高 | Redis 挂/丢数据即超卖 |
  | ✅ Redis Lua 预扣 + DB 条件更新 | 双层保险：Redis 挡并发、DB 最终正确；Redis 不可用可降级 | 两套状态需对账（C12 / S9） |
  | 分布式锁（Redis lock / ZooKeeper） | 直观 | 锁粒度粗、性能差、有阻塞，不推荐做库存扣减 |
- **实现**：`stock:{skuId}` Lua 脚本原子判断+扣减 → DB `UPDATE t_stock SET available_stock = available_stock - ? WHERE sku_id=? AND available_stock >= ?` → 插入 `t_stock_reservation(RESERVED)`；部分 SKU 失败回补已扣 Redis+DB（补偿）。`t_stock_reservation` 唯一键 `(order_no, sku_id)` 防止同单重复预扣。
- **验证**：✅ 实测（`ReserveStockConcurrencyTest`）：库存 10、50 线程并发 → 成功恰 10、`available_stock=0`、无负数；Redis 异常降级 `NO_KEY` 单测 + 并发测试（Redis 桩为降级态）均不超卖；部分失败回补见 `ReserveStockCmdExeTest`。详见 `docs/cases/C2-stock-oversell.md`。

### C3 热点库存分桶与对账

- **问题**：单 SKU 库存行被上万 QPS 打满（大促秒杀）。
- **方案对比**：`SELECT ... FOR UPDATE` 行锁 → 串行化，QPS 极低；单行 Redis + Lua → 单线程 Redis 成为瓶颈；**分桶**：把 1000 库存拆成 20 桶×50，请求哈希到桶，各自扣减，Redis 侧也按桶 key。
- **实现**：`t_stock_bucket(sku_id, bucket_no, available_stock)`；预扣时 `bucket = hash(orderNo) % N`，桶空则按顺序找下一个有货桶（容忍策略）。
- **验证**：✅ 实测（`BucketOversellConcurrencyTest`，H2 真实 SQL）：4 桶共 10、50 线程各预扣 1 → 成功恰 10、桶余额合计 0、无负数、预扣均记录桶号；对账 `ReconcileStockCmdExeTest` + `ReconcileStockH2Test` 覆盖差异 OPEN / 更新 / RESOLVED / 重新 OPEN / Redis 无 key 跳过，支持人工制造差异（`redis-cli DECRBY stock:1001 5`）。详见 `docs/cases/C3-hot-stock-bucket.md`。
- **边界**：分桶后「总额度」管理复杂（补货要按桶分摊），下单失败重试需要回补对应桶。

### C4 超时未支付自动关单

- **方案对比**：Redis 过期回调（不可靠）、定时扫表（简单但延迟/扫描压力）、✅ **延迟消息 + 定时扫描兜底**（消息为主，扫描 10s 兜底）。
- **实现**：下单 afterCommit 发 `ORDER_TIMEOUT_CHECK` 延迟消息；`handleTimeout` 幂等（`t_consumed_message` + CAS）；`OrderTimeoutScanner` 走 `idx_status_expire` 扫过期订单。
- **验证**：短超时订单自动关闭；重复消息不会重复释放库存；模拟延迟消息丢失 → 扫描仍能关单。

### C5 支付回调

- **问题**：渠道重复回调、乱序（先成功后失败通知）、伪造回调、回调金额与订单不符；回调与超时关单并发。
- **实现**：`t_payment` 状态 CAS（`INIT → SUCCESS`）；Outbox 发 `ORDER_PAID`；order 侧消费幂等 + `WHERE status=PENDING_PAYMENT` 的 CAS → 支付与超时只有一个生效。
- **已补（M3）**：HMAC-SHA256 验签 + ±300s 时间窗（`B_SIGNATURE_INVALID` / `B_CALLBACK_EXPIRED`）、回调金额 = 支付单金额（`B_PAYMENT_AMOUNT_MISMATCH`）、order 消费再校验金额；回调幂等返回当前状态。
- **验证**：✅ 实测：16 线程并发回调只推进一次且仅 1 条 `ORDER_PAID`（`PaymentCallbackConcurrencyTest`）；支付与超时并发 10 轮互斥（`OrderPaidVsTimeoutConcurrencyTest`）；签名/过期/金额不符均拒绝（`HmacCallbackSignerTest`、`PaymentCallbackCmdExeTest`、`HandleOrderPaidCmdExeTest`）。详见 `docs/cases/C5-payment-callback.md`。

### C6 分布式事务

- **方案对比**

  | 方案 | 一致性 | 性能 | 复杂度 | 适合 |
  | --- | --- | --- | --- | --- |
  | XA / 2PC（Seata AT） | 强一致 | 低 | 中（依赖 TC） | 内部短事务、简单链路 |
  | TCC | 强一致 | 中 | 高（三接口+幂等+悬挂处理） | 资金类核心链路 |
  | Saga | 最终一致 | 高 | 中（补偿逻辑） | 长链路、跨业务 |
  | ✅ 本地消息表 + 补偿（Outbox） | 最终一致 | 高 | 低 | 订单/库存/支付这种「先校验、后确认」 |
- **为什么选它**：下单是「库存预扣（可回滚）→ 订单落库（可取消）→ 支付（独立）」链路，天然适合最终一致 + 补偿；XA 在跨服务下吞吐低且需要全局锁。
- **实现**：订单创建失败 → `inventory.release(orderNo)` 补偿；支付成功 → `ORDER_PAID` 事件驱动确认库存；所有补偿/事件都幂等。
- **验证**：✅ 实测：支付 vs 超时并发 10 轮每轮只有一方生效（`OrderPaidVsTimeoutConcurrencyTest`）；MQ 不可用 → Outbox 退避重试 / 超限 DEAD / 恢复后 SENT（`OutboxRelayFailureTest`）；预扣后失败补偿（`CreateOrderCmdExeTest` + 并发测试净占用=1）。详见 `docs/cases/C6-distributed-transaction.md`。

### C7 消息可靠性

| 问题 | 方案 |
| --- | --- |
| 本地事务成功但消息丢失 | Transactional Outbox（同事务写 `t_outbox`，Relay 异步投递） |
| 投递失败 | 指数退避重试，超过 max-retry → `DEAD` + 告警 |
| 重复消费 | `t_consumed_message` PK 去重 + 业务 CAS 兜底 |
| 乱序 | 需要顺序时用顺序消息（按 `orderNo` 做 sharding key），或状态机丢弃非法迁移 |
| 堆积 | 消费并行度、批量、监控 lag |

### C8 取消 / 退款与库存回补（C8 合并 S6+S12）

- 用户取消：`PENDING_PAYMENT → CANCELLED`（CAS），`inventory.release` 幂等回补（RESERVED → RELEASED 才回补，防重复）。
- 已支付取消 → 退款：退款单 `t_refund`（部分退款、幂等键 `refund_no`、累计退款 ≤ 实付），退款成功后发 `Refunded` 事件；是否回补库存取决于是否已发货。
- **验证**：✅ 实测：并发部分退款 20 线程 × 100 分（实付 1000）恰 10 成功、累计 1000（`RefundConcurrencyTest`）；同幂等键 16 线程仅 1 笔；订单全额退款 → REFUNDED + `restock`，部分退款保持 PAID（`HandleOrderRefundedCmdExeTest`、`RestockStockCmdExeTest`）。详见 `docs/cases/C8-cancel-refund-restock.md`。

### C9 履约（S13）

`PAID → SHIPPED → COMPLETED`；发货写履约流水；「超时自动确认收货」定时任务；验证状态非法迁移被拒。

### C10 价格计算与优惠（S11）

- 经典问题：**试算与结算不一致**（优惠券在结算时已失效）、**优惠叠加/互斥**、**分摊到行**（退款按分摊金额退）。
- 设计：结算页「试算」与「提交订单」走同一 `PriceCalculator` 纯函数；提交时把 `price_snapshot`（原价/优惠/实付/分摊）写入订单；优惠券用 CAS 核销（`status: UNUSED → USED`）；金额分摊用最大余数法保证合计相等。
- **验证**：✅ 实测：`PriceCalculatorTest` 11 例（满减边界/最高档不叠加/券叠加/封底 0/分摊不变量）；`UserCouponConcurrencyTest`（H2，20 线程同券 → 恰 1 单成功、券只核销一次、取消退券可复用）。详见 `docs/cases/C10-pricing-coupon.md`、`docs/cases/C11-money-precision.md`。

### C11 金额与精度

- 全部 `long` 分；`Money` 值对象封装加减/比较；禁止 `double`；退款/分摊用整数运算 + 余数分配；对账时逐单比对字符串化金额。

### C12 订单号、深分页、归档与分片（S16，已完成核心部分）

- **游标分页**：`GET /api/orders/cursor`，`(created_at, id) < (?, ?)` 走 `idx_user_created (user_id, created_at DESC, id DESC)`；返回 `{items, nextCursor, hasMore}`；游标 `base64url(epochMilli:id)`，非法游标 400，size 上限 100。offset 分页保留兼容。
- **归档**：`t_order_archive` / `t_order_item_archive`；只搬终态（COMPLETED/CANCELLED/REFUNDED）且 `updated_at` 早于 `now - 90 天`；`OrderArchiveJob` 每批 500 单同事务 `INSERT ... SELECT` + `DELETE`；`order.archive.*` 可配。
- **分片路由**：`ShardRouter`（按 `user_id` 取模 64；订单号 `O<两位分片>-<雪花ID>` 内嵌分片位，点查零广播）；设计文档 `docs/sharding.md`（分片键选型 / 路由矩阵 / ShardingSphere 对比 / 迁移路径）。
- **验证**：✅ 实测：`DeepPaginationTest`（H2 3000 行 150 页，offset 与游标序列完全一致；如实记录 H2 上游标不更快，见 `docs/cases/C12`）；`ArchiveOrdersCmdExeTest` 4 例（只搬超期终态 / 明细同搬 / 重复幂等 / 冲突整批回滚）；`ShardRouterTest` 5 例；`ListOrdersCursorQryExeTest` 6 例。详见 `docs/cases/C12-order-no-and-sharding.md`。

### C13 流量治理（S14，已完成限流部分）

- **已实现**：Sentinel 进程内 QPS 限流（`order:create`，`order.rate-limit.create-qps` 默认 100），超限快速失败 → `B_RATE_LIMITED`（429），在 Controller 入口第一行、先于幂等键与库存；被单独打点 `order.create{result=rate_limited}`。规则按资源名合并注册（`FlowRuleManager.loadRules` 是整体替换，多资源共存不能各自 `loadRules`）。
- **验证**：✅ 实测：`CreateOrderRateLimiterTest`（阈值内全放行 / QPS=1 首请求放行后续拒绝 / 资源隔离）；`OrderControllerTest`（限流不调用下单服务、不计 created、计 rate_limited）。
- **未做（扩展）**：熔断降级（预扣超时 → 降级提示）、缓存（SKU 本地 + Redis）、队列削峰；k6 阶梯压测脚本已写好（`scripts/k6-order.js`，0→10→30→60→100 VU + 阈值），但本机无 k6/无 Docker **未实测**，见 `docs/perf.md §4.2`。

### C14 可观测性（S15，已完成核心部分）

- **已实现**：`X-Trace-Id` 入口读取/生成 → MDC(`traceId`) → 响应头回写 → `finally` 清理，日志 pattern `%X{traceId:-}`；Feign `RequestInterceptor` 透传；Micrometer + Actuator `/actuator/prometheus`；业务指标 `order.create{result}` + `order.create.latency`、`order.cancel`、`payment.callback`、`payment.refund`、`inventory.reserve`、`biz.errors{code}`、`outbox.messages{status}`（`OutboxGauge` 定时采集）。MQ 链路 traceId 暂不透传（文档注明）。
- **验证**：✅ 实测：`TraceIdFilterTest`、`TraceIdFeignInterceptorTest`、`OrderControllerTest`、`OutboxGaugeTest`（H2 真实 count）。
- **未做（扩展）**：OTel Span / 耗时分解、Alertmanager 告警规则、Grafana 面板（需要真实运行环境）。

---

## 6. 工程实践与规范

> 落地约定（分层 / 包结构 / CQRS / 异常与错误码 / 命名 / 测试）见 **[COLA-SPEC.md](COLA-SPEC.md)**，本节只讲测试策略与文档模板。

### 6.1 测试策略

| 层次 | 工具 | 覆盖 |
| --- | --- | --- |
| 单元测试 | JUnit 5 + Mockito | 状态机、金额、幂等冲突分支、库存补偿（现有 238 个） |
| 并发测试 | JUnit + `CountDownLatch`/`ExecutorService` + H2（`MODE=MySQL`）+ 真实事务（`testsupport.H2Db`） | 同 key 并发、库存并发、支付与超时并发、支付回调并发 |
| 集成测试 | Spring Boot Test + H2（无 docker 时） / Testcontainers（有 docker 时） | API → Service → Mapper |
| 压测 | k6 阶梯压测（`scripts/k6-order.js`）+ 进程内基准（`OrderPathBenchmarkTest`） | 下单吞吐、超卖校验、RT 分布（基准已实测，k6 待有 Docker 环境执行） |
| 故障注入 | 可配置开关 + 单测模拟 | MQ 不可用、Redis 不可用、DB 异常、消息重复/延迟 |

并发测试模板（示例）：

```java
int threads = 50;
ExecutorService pool = Executors.newFixedThreadPool(threads);
CountDownLatch start = new CountDownLatch(1), done = new CountDownLatch(threads);
for (int i = 0; i < threads; i++) pool.submit(() -> { start.await(); try { createOrder(sameKey); } finally { done.countDown(); } });
start.countDown(); done.await();
assertEquals(1, orderMapper.selectCount(null));  // 只生成 1 单
```

### 6.2 案例文档模板（`docs/cases/Cxx-*.md`）

```
# Cxx 标题
## 场景（业务里发生了什么）
## 问题（为什么会坏）
## 方案对比（表格：方案/优点/缺点/结论）
## 实现（表结构、类、时序）
## 验证（测试/压测/故障注入，给出可复现命令与结果）
## 边界（不适用的场景、代价）
## 思考题（留给读者的延伸问题）
```

### 6.3 提交与 ADR

- 提交信息：`feat(order): ...` / `fix(inventory): ...` / `docs(case): Cxx ...`
- ADR 编号：`docs/adr/0001-...md`（现状在 `architecture.md §6`，后续独立成文件）

---

## 7. 路线图

| 里程碑 | 内容 | 验收（可验证） | 文档产出 | 状态 |
| --- | --- | --- | --- | --- |
| **M1 领域模型与状态机** | `OrderStatus` 状态迁移表 + `t_order_status_log` 流水；状态机单测覆盖所有非法迁移 | 非法迁移被拒的测试全绿；每次状态变化有流水 | `C10` 草稿 | ✅ |
| **M2 一致性加固** | 分布式事务故障演练（预扣失败回补、MQ 不可用、Redis 不可用降级）；并发幂等/超卖/支付回调并发测试 | 新增并发+故障注入测试全绿；文档记录实测结果 | `C1 C2 C6 C7` | ✅ |
| **M3 支付与逆向** | 回调验签 + 金额校验；退款单（全额/部分、幂等）；取消/退款库存回补规则 | 退款/取消相关测试全绿；重复回调/并发只生效一次 | `C5 C8` | ✅ |
| **M4 热点与对账** | `t_stock_bucket` 分桶 + Redis/DB 库存对账任务 + `t_reconcile_diff` | 分桶后并发不超卖；对账任务能发现人工制造的差异 | `C3 C12` | ✅ |
| **M5 价格与优惠** | `PriceCalculator` 纯函数 + 价格快照 + 优惠券核销 CAS | 优惠组合用例表全绿；同券并发只核销一次 | `C10`（价）`C11` | ✅ |
| **M6 流量治理与可观测** | Sentinel 限流/降级、Micrometer 指标、TraceId 透传、k6 阶梯压测报告 | 压测报告（QPS/RT/错误率）+ 指标截图/日志 | `C13 C14` | ✅（k6 压测未实测） |
| **M7 数据规模** | 游标分页、归档表、分片路由设计（文档 + 最小实现） | 深分页对比测试；路由单测 | `C12`（S16） | ✅ |

> 顺序原则：**先把「 correctness（正确性）」练扎实（M1–M3），再练「performance / scale」（M4–M7）**。

---

## 8. 现状差距（gap analysis）

| 场景 | 现状 | 缺口 |
| --- | --- | --- |
| S1 下单主链路 | ✅ | — |
| S2 幂等下单 | ✅ 实现 + 并发验证 | — |
| S3 库存防超卖 | ✅ Lua + DB 条件更新 + 分桶 + 并发/降级验证 | — |
| S4 超时关单 | ✅ 延迟消息 + 扫表 | 延迟消息丢失注入（扫描兜底单测已覆盖） |
| S5 支付回调 | ✅ 幂等 + CAS + 验签 + 金额校验 + 并发验证 | 真实渠道证书验签留作扩展 |
| S6 取消回补 | ✅ 取消/退款回补规则 + 幂等验证 | — |
| S7 分布式事务 | ✅ Outbox + 补偿 + 并发/故障验证 | 见 `docs/cases/C6`（TCC/Saga 对照已补） |
| S8 消息可靠性 | ✅ | 缺顺序消息、堆积监控 |
| S9 对账 | ✅ 定时对账 + `t_reconcile_diff`（OPEN/RESOLVED） | 自动修复差异（按 DB 刷新 Redis）暂不做 |
| S10 状态流水 | ⬜ | `t_order_status_log` + 写入 |
| S11 价格优惠 | ✅ PriceCalculator + 价格快照 + 券 CAS 核销/退券 + 试算 | 规则表化（运营可配）留作扩展 |
| S12 退款 | ✅ 全额/部分 + 幂等 + 并发上限 + `ORDER_REFUNDED` | 异步渠道退款回调（mock 同步成功） |
| S13 履约 | 🟡 状态枚举有 | 发货/收货接口 + 定时自动确认 |
| S14 流量治理 | ⬜ | Sentinel + 缓存 + 分桶 |
| S15 可观测 | ⬜ | TraceId 透传、Micrometer、告警 |
| S16 数据规模 | ⬜ | 分片路由设计、归档、游标分页实测 |

---

## 9. 度量与对照实验（怎么证明学到了）

- **正确性指标**：并发下超卖数 = 0；重复请求生成订单数 = 1；消息重复消费生效次数 = 1；故障注入后最终一致（≤ 重试窗口）。
- **性能指标**（目标，待压测填写实测值）：下单 P99、库存预扣 TPS；Redis 预扣 vs 纯 DB 条件更新 的 QPS 对比；单桶 vs 分桶 的 TPS 对比。
- **实验清单**：`scripts/` 下每个实验一个脚本 + `docs/cases/` 一份结果记录（含机器配置、并发数、结果表）。
- 诚实原则：没有实测的数据一律标注「待实测」，不写进 README 的结论区。

---

## 10. 延伸阅读（可选）

- 领域驱动设计（聚合、值对象、领域事件）
- 分布式事务的 4 种模式（2PC/TCC/Saga/本地消息表）
- 幂等设计（唯一键、状态机、token）
- 高并发库存扣减（分桶、Redis Lua、队列削峰）
- RocketMQ 消息可靠性与顺序消息
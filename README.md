<div align="center">

# order-platform

**企业级订单域微服务系统** · Java 21 · Spring Cloud Alibaba

[![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Cloud Alibaba](https://img.shields.io/badge/Spring%20Cloud%20Alibaba-2023.0.3.2-6DB33F?style=flat-square)](https://github.com/alibaba/spring-cloud-alibaba)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?style=flat-square&logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white)](https://redis.io/)
[![RocketMQ](https://img.shields.io/badge/RocketMQ-5.x-D25A2D?style=flat-square)](https://rocketmq.apache.org/)

</div>

---

## 这个项目展示什么

用一条 **下单 → 库存预扣 → 支付 → 超时关单 → 失败补偿** 的完整链路，展示 Java 后端的微服务架构与工程落地能力：

- **微服务治理**：Spring Cloud Gateway 统一入口、Nacos 服务发现、OpenFeign 服务调用
- **订单域建模**：订单状态机、幂等下单（`Idempotency-Key`）、超时关单
- **消息可靠性**：Transactional Outbox 本地消息表、RocketMQ 延迟消息、消费幂等、指数退避重试、死信标记
- **Redis**：Lua 脚本原子预扣库存、释放回补、不可用时自动降级到 DB
- **数据库设计**：索引设计（复合索引 / 唯一索引）、条件更新（防超卖）、游标（seek）分页、订单归档表 + 归档任务、分片路由（订单号内嵌分片位，见 `docs/sharding.md`）、慢 SQL 排查清单
- **流量治理与可观测性**：Sentinel 进程内限流（下单接口 QPS 阈值，超限 429 `B_RATE_LIMITED`）、Micrometer + Actuator `/actuator/prometheus` 业务指标（`order.create` / `biz.errors` / `outbox.messages` 等）、`X-Trace-Id` 入口生成 + MDC + Feign 透传
- **工程化**：测试（238 个用例：单元 + 并发/故障注入，含 18 条 ArchUnit 架构规则）、Docker Compose 一键基础设施、演示脚本、k6 阶梯压测脚本

> 📚 **学习视角**：本项目同时作为「电商下单经典场景」的学习型案例库来建设 —— 每个机制都按「场景 → 问题 → 方案对比 → 实现 → 验证 → 边界」沉淀。
> 完整的学习路线、场景地图（16 个场景）与里程碑见 **[docs/DESIGN.md](docs/DESIGN.md)**。

## 架构

```mermaid
flowchart LR
    Client -->|HTTP :8080| GW[gateway]
    GW -->|lb://order-service| OS[order-service :8081]
    GW -->|lb://inventory-service| IS[inventory-service :8082]
    GW -->|lb://payment-service| PS[payment-service :8083]
    OS -->|OpenFeign| IS
    OS <-->|MQ: ORDER_TIMEOUT_CHECK / ORDER_PAID| MQ[(RocketMQ)]
    PS -->|outbox: ORDER_PAID| MQ
    OS --> DB[(MySQL)]
    IS --> DB
    PS --> DB
    IS --> Redis[(Redis)]
```

更详细的架构、时序图与设计决策见 **[docs/architecture.md](docs/architecture.md)**。

## 模块

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `common` | — | 公共 DTO / 枚举 / 错误码 / Snowflake / Outbox 与消费幂等基础设施 |
| `gateway` | 8080 | 统一入口、路由转发、注入 `X-Request-Id` |
| `order-service` | 8081 | 订单创建（幂等）、状态机、超时关单、支付事件消费、Outbox 投递 |
| `inventory-service` | 8082 | 库存预扣 / 确认 / 释放 / 回补（Redis Lua + DB 条件更新/分桶）+ 定时对账 |
| `payment-service` | 8083 | 支付单、回调（mock）、Outbox 发布 `ORDER_PAID` |

## 快速开始

### 1. 启动基础设施

```bash
cd docker
docker compose up -d          # mysql / redis / nacos / rocketmq namesrv + broker
docker compose ps             # 等 mysql 变为 healthy
```

### 2. 启动 4 个服务（4 个终端）

```bash
mvn -pl order-service -am spring-boot:run
mvn -pl inventory-service spring-boot:run
mvn -pl payment-service spring-boot:run
mvn -pl gateway spring-boot:run
```

> 也可以全部容器化：`cd docker && docker compose --profile app up -d --build`

### 3. 一键演示

```bash
./scripts/demo.sh
```

脚本会走完：创建订单 → 重复 Idempotency-Key 提交（返回同一订单）→ 查单 → 查库存（已预扣）→ 创建支付单 → 支付回调 → 查询订单状态 `PAID`。

## API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/orders` | 创建订单（Header `Idempotency-Key` 可选，带上即幂等；body 可带 `userCouponId`） |
| `POST` | `/api/orders/price-preview` | 价格试算（与下单共用 PriceCalculator：满减 + 优惠券 + 行分摊） |
| `GET` | `/api/orders/{orderNo}` | 查询订单 |
| `POST` | `/api/orders/{orderNo}/cancel` | 取消订单（释放库存） |
| `GET` | `/api/orders?userId=&page=&size=` | 用户订单分页（offset，浅页/兼容） |
| `GET` | `/api/orders/cursor?userId=&cursor=&size=` | 用户订单游标分页（seek，深页推荐；返回 `{items,nextCursor,hasMore}`） |
| `GET` | `/api/orders/{orderNo}/status-logs` | 订单状态流水（按时间正序） |
| `POST` | `/api/inventory/reserve` | 预扣库存（order-service 内部调用） |
| `POST` | `/api/inventory/confirm` | 确认扣减 |
| `POST` | `/api/inventory/release` | 释放预扣 |
| `POST` | `/api/inventory/restock` | 全额退款回补已确认的预扣 |
| `GET` | `/api/inventory/{skuId}` | 查询库存 |
| `GET` | `/api/inventory/reconcile-diffs` | 查询库存对账差异（OPEN、RESOLVED） |
| `POST` | `/api/payments` | 创建支付单 |
| `POST` | `/api/payments/{payNo}/callback` | 支付回调（mock 渠道，需 HMAC-SHA256 签名 + 金额 + 时间戳） |
| `POST` | `/api/payments/{payNo}/refunds` | 退款（全额 / 部分，Header `Idempotency-Key` 可选） |
| `GET` | `/api/payments/{payNo}/refunds` | 支付单的退款记录 |
| `GET` | `/api/payments?orderNo=` | 查询订单的支付单 |

统一响应结构：`{ "code": "0", "message": "OK", "data": ... }`（`code = "0"` 成功；错误码为字符串语义码，如 `B_ORDER_NOT_FOUND`）。

## 关键设计

### 1. 幂等下单

`Idempotency-Key` 对应 `t_idempotent.idem_key` 主键：

- 先查：命中且已有 `resultRef` → 直接返回已存在的订单；
- 并发重复：两个请求同时到达时，后插入 `t_idempotent` 的请求触发唯一键冲突 → 事务回滚 → Controller 捕获 `DuplicateKeyException` 后按 key 重查并返回首个请求的订单；
- 幂等记录与订单创建在同一事务内，不会出现「订单已建但幂等记录丢失」。

### 2. 库存不超卖

1. Redis Lua 原子预扣：`if stock >= qty then decrby else return 0`（单线程执行，无并发窗口）；
2. DB 兜底条件更新：`UPDATE t_stock SET available_stock = available_stock - ? WHERE sku_id = ? AND available_stock >= ?`；
3. `t_stock_reservation (order_no, sku_id)` 唯一键：同一订单的同一 SKU 不会重复预扣；
4. Redis key 不存在（未预热）时降级为纯 DB 条件更新。

### 3. 超时关单

- 下单后事务提交时发送 RocketMQ **延迟消息** `ORDER_TIMEOUT_CHECK`（延迟 = `order.expire-minutes`）；
- 消费端检查订单状态：仍为 `PENDING_PAYMENT` → 条件更新为 `CANCELLED` → 释放库存 → 写 Outbox；
- 兜底：`OrderTimeoutScanner` 每 10s 扫描过期订单，复用同一幂等逻辑（延迟消息丢失也不漏单）；
- 幂等：`t_consumed_message` 以 `timeout:{orderNo}` 为主键。

### 4. 消息可靠性（Outbox）

- 业务数据与 `t_outbox` 记录**同一事务**写入；
- `OutboxRelay` 定时扫描 `PENDING` 消息投递 RocketMQ，失败按指数退避重试（5s、10s、20s…），超过 5 次标记 `DEAD`；
- 消费端 `t_consumed_message` 主键去重（至少一次投递 + 幂等消费 = 效果一次）；
- 状态推进全部用条件更新（`WHERE status = 期望状态`），支付回调与超时并发时只有一个生效。

## 测试

```bash
mvn test
```

共 238 个测试（单元 + H2 并发/故障注入），覆盖：

| 模块 | 覆盖点 |
| --- | --- |
| `common` | Snowflake 唯一性 / 单调递增 / 非法参数；订单状态机合法与非法迁移 |
| `order-service` | 领域模型（Order 状态机 / Money / PriceCalculator / ShardRouter）· Command Executor（下单 / 取消 / 超时 / 支付成功 / 退款事件 / 归档）· Query Executor（含 offset 与游标分页）· 状态流水 · 限流器（Sentinel 资源隔离/阈值）· TraceId 过滤器与 Feign 拦截器 · Outbox Gauge · Controller 指标 · 进程内基准 · ArchUnit 架构规则 |
| `inventory-service` | 领域（Stock 不变量 / 预扣状态）· Reserve / Confirm / Release / Restock / Reconcile / GetStock 执行器（幂等 / Redis 三态与降级 / 热点分桶 / 对账差异）· Redis Lua 三态映射单测 · 并发不超卖 / 分桶并发 · ArchUnit 规则 |
| `payment-service` | 领域（Payment 只允许 INIT 迁移）· Create / Callback（验签 + 时间窗 + 金额校验）/ Refund / Get / List 执行器 · 回调并发 / 退款并发（防超退）· Gateway 单测 · ArchUnit 规则 |

> 单元测试使用 Mockito 隔离 DB / Redis / MQ；并发与故障注入测试用 H2（`MODE=MySQL`）+ 真实 Mapper + 真实事务（`testsupport/H2Db`，不依赖 Docker）：同 key 并发下单、库存并发不超卖、支付 vs 超时并发、支付回调并发、Outbox 投递失败重试/死信。端到端链路的验证方式见 `scripts/demo.sh`。

## 目录结构

```
order-platform/
├── common/              公共模块（DTO / 枚举 / Snowflake / Outbox / 消费幂等）
├── gateway/             Spring Cloud Gateway
├── order-service/       订单服务（COLA 分层：adapter / app / domain / infrastructure）
├── inventory-service/   库存服务（COLA 分层）
├── payment-service/     支付服务（COLA 分层）
├── docker/              docker-compose.yml、mysql/init.sql、rocketmq/broker.conf、Dockerfile
├── scripts/             demo.sh、k6-order.js
├── openspec/            SDD：specs/（系统行为契约）、changes/（进行中与归档的变更）
└── docs/                DESIGN.md、COLA-SPEC.md、SDD.md、architecture.md、perf.md
```

## 文档

- [AGENTS.md](AGENTS.md) — **AI 工具总入口**：先读什么、SDD 工作流、命令、约定
- [openspec/](openspec/) — SDD 规格：`specs/` 是系统当前行为（权威），`changes/` 是进行中的变更
- [docs/SDD.md](docs/SDD.md) — SDD 规范：为什么用 OpenSpec、目录约定、change 生命周期、写作与评审规则
- [docs/DESIGN.md](docs/DESIGN.md) — 学习型设计蓝图：16 个场景地图、方案对比、里程碑与验收标准
- [docs/COLA-SPEC.md](docs/COLA-SPEC.md) — 实现规范（COLA 风格）：分层/包结构、CQRS、异常与错误码、命名、测试、PR 自检清单
- [docs/architecture.md](docs/architecture.md) — 架构总览、时序图、可靠性设计、状态机、ADR
- [docs/perf.md](docs/perf.md) — 索引设计、深分页优化（含实测）、慢 SQL 排查清单、压测方法
- [docs/sharding.md](docs/sharding.md) — 分库分表与订单号设计（分片键选型、路由矩阵、迁移路径）
- [docs/cases/](docs/cases/) — 案例文档（C1 幂等下单 / C2 防超卖 / C6 分布式事务 / C7 消息可靠性 / C12 分页归档分片 / C13 限流 / C14 可观测 …）

## License

[MIT](LICENSE)
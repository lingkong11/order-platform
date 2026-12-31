# order-platform — 项目上下文

> 这份文件是给「第一次打开本仓库的人 / AI Agent」看的入口。
> 行为契约以 `openspec/specs/` 为准，变更过程记录在 `openspec/changes/`。

## 1. 这是什么

电商**订单域**微服务参考实现，同时作为学习型项目：每个机制都按「场景 → 问题 → 方案对比 → 实现 → 验证 → 边界」沉淀（见 `docs/DESIGN.md`）。

- 语言/框架：Java 21、Spring Boot 3.3.5、Spring Cloud Alibaba 2023.0.3.2（Gateway / Nacos / OpenFeign）
- 存储与中间件：MySQL 8（MyBatis-Plus）、Redis 7（Lua 脚本）、RocketMQ 5
- 构建：Maven 多模块，`mvn test` 可跑全部单测（无 Docker 依赖）

## 2. 模块与端口

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `common` | — | 跨服务契约：DTO、MQ 事件、枚举、`Result`、`ErrorCode`、`BizException`、Outbox、消费幂等、Snowflake |
| `gateway` | 8080 | 统一入口、路由、注入 `X-Request-Id` |
| `order-service` | 8081 | 订单创建（幂等）、状态机、取消、超时关单、支付成功消费、Outbox 投递 |
| `inventory-service` | 8082 | 库存预扣 / 确认 / 释放 / 查询（Redis Lua + DB 条件更新） |
| `payment-service` | 8083 | 支付单、回调（mock 渠道）、通过 Outbox 发布支付成功事件 |

## 3. 数据表

`t_order`、`t_order_item`、`t_stock`、`t_stock_bucket`、`t_stock_reservation`、`t_payment`、`t_refund`、`t_outbox`、`t_consumed_message`、`t_idempotent`、`t_order_status_log`、`t_user_coupon`、`t_reconcile_diff`、`t_order_archive`、`t_order_item_archive`
（建表脚本：`docker/mysql/init.sql`）

## 4. 外部接口（摘要）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/orders` | 创建订单（可选 `Idempotency-Key` 头） |
| GET | `/api/orders/{orderNo}` | 订单详情 |
| POST | `/api/orders/{orderNo}/cancel` | 取消订单 |
| GET | `/api/orders?userId=&page=&size=` | 用户订单分页（offset） |
| GET | `/api/orders/cursor?userId=&cursor=&size=` | 用户订单游标分页（seek） |
| POST | `/api/orders/price-preview` | 价格试算 |
| GET | `/api/orders/{orderNo}/status-logs` | 状态流水 |
| POST | `/api/inventory/reserve` · `/confirm` · `/release` · `/restock` | 库存预扣 / 确认 / 释放 / 退款回补 |
| GET | `/api/inventory/reconcile-diffs` | 库存对账差异 |
| GET | `/api/inventory/{skuId}` | 查询库存 |
| POST | `/api/payments` | 创建支付单 |
| POST | `/api/payments/{payNo}/callback?success=` | 支付回调（mock） |
| GET | `/api/payments/{payNo}` · `/api/payments?orderNo=` | 支付单查询 |
| POST | `/api/payments/{payNo}/refunds` · GET 同路径 | 退款 / 退款记录（可选 `Idempotency-Key`） |
| GET | `/actuator/prometheus` | 指标（三个服务均暴露） |

## 5. 文档地图（按阅读顺序）

1. `AGENTS.md` —— 任何 AI 工具的总入口
2. `openspec/config.yaml` —— OpenSpec 配置（context / rules / apply 指引）
3. `openspec/specs/**` —— **系统当前行为**（需求 + 场景）
4. `openspec/changes/**` —— 进行中的变更；`archive/` 是历史
5. `docs/DESIGN.md` —— 学习蓝图：16 个场景、方案对比、里程碑 M1–M7
6. `docs/COLA-SPEC.md` —— 实现规范：分层、CQRS 命名、错误码、测试、PR 清单
7. `docs/architecture.md` · `docs/perf.md` —— 架构时序 / 索引与压测

## 6. 在改什么（2026-12-31，进行中：无；M1–M7 里程碑全部完成）

| change | 状态 | 说明 |
| --- | --- | --- |
| `archive/2026-12-30-refactor-cola-layering` | 已归档 | M0：order-service 按 COLA 分层重构 + 字符串错误码 + ArchUnit（行为不变） |
| `archive/2026-12-30-add-order-status-log` | 已归档 | M1：状态变更流水 `t_order_status_log` + `GET /api/orders/{orderNo}/status-logs` |
| `archive/2026-12-30-refactor-cola-layering-inventory-payment` | 已归档 | M0 收尾：inventory / payment 同构 COLA 分层 + ArchUnit |
| `archive/2026-12-30-m2-consistency-hardening` | 已归档 | M2：H2 并发/故障注入测试 + Redis 异常降级（cases C1/C2/C6/C7） |
| `archive/2026-12-30-m3-payment-refund` | 已归档 | M3：回调验签 + 金额校验 + 退款/REFUNDED/restock（cases C5/C8） |
| `archive/2026-12-30-m4-bucket-reconcile` | 已归档 | M4：热点库存分桶 + 库存对账（case C3） |
| `archive/2026-12-30-m5-pricing-coupon` | 已归档 | M5：PriceCalculator + 价格快照 + 优惠券 CAS（cases C10/C11） |
| `archive/2026-12-31-m6-traffic-observability` | 已归档 | M6：Sentinel 限流 429 + Micrometer 指标 + TraceId 透传 + 进程内基准（cases C13/C14） |
| `archive/2026-12-31-m7-data-scale` | 已归档 | M7：游标分页 + 订单归档 + 分片路由最小实现（238 测试全绿，case C12，docs/sharding.md） |

## 7. SDD 工作流速查

详见 `docs/SDD.md`。一句话：**先改 `openspec/` 下的提案与规格，再写代码，最后归档把 delta 合入 `openspec/specs/`**。

```text
探索（可选） → propose: 新建 openspec/changes/<id>/（proposal / design / tasks / specs delta）
            → apply: 按 tasks.md 实现，勾选任务
            → archive: 移到 changes/archive/YYYY-MM-DD-<id>/，delta 合入 openspec/specs/
```

命名：change id 用 kebab-case 动词开头（`add-` / `fix-` / `refactor-` / `remove-`）；
capability 用领域路径（`order/order-lifecycle`、`inventory/stock-reservation`）。

## 8. 约定速记

- 金额一律 `long` 记「分」；订单号 `O<两位分片>-<雪花ID>`（`ShardRouter.newOrderNo`，旧格式 `O<雪花ID>` 仍可查询）。
- 状态变更走聚合方法 + 条件更新（CAS），非法迁移抛 `BizException`。
- 写操作的 `@Transactional` 只在 app 层；domain 层不依赖 Spring。
- 跨服务调用经 Gateway 接口，不直接注入 FeignClient。
- 所有跨服务事件走 Outbox，消费方用 `messageId` 幂等。
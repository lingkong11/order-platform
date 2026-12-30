# Design

## Context

- 规范：`docs/COLA-SPEC.md`；同一套规则已在 `order-service` 落地（`openspec/changes/archive/2026-12-30-refactor-cola-layering/`）
- 现状：`InventoryServiceImpl`（约 250 行，混了 Lua 脚本、SQL 条件更新、补偿）、`PaymentServiceImpl`（约 120 行，回调状态机 + outbox）
- 约束：行为不变；现有 16 + 7 个测试的覆盖点必须全部保留（改写为 Executor 级测试）；不新增运行时依赖

## Goals / Non-Goals

**Goals:**

- 两个服务分层、命名符合 `docs/COLA-SPEC.md`
- 领域对象可脱离 Spring 单测；Executor 只依赖 domain 的 Gateway
- 每个服务一个 `ArchitectureTest`

**Non-Goals:**

- 不改行为、不改 API、不改表结构
- 不做退款 / 验签（M3 另开 change）
- 不把 `common` 的 Outbox / 消费幂等基础设施下沉重构

## Decisions

### D1：inventory 的分层与「三态」建模

Redis Lua 预扣的结果有三态：`DEDUCTED` / `INSUFFICIENT` / `NO_KEY`（key 不存在或 Redis 异常 → 降级 DB）。

| 层 | 类型 | 职责 |
| --- | --- | --- |
| domain | `Stock`（skuId, skuName, totalStock, availableStock；`hasEnough(qty)`） | 可用库存不变量 |
| domain | `StockReservation`（`isReserved()` / `isActive()` / `reserved(...)` 工厂） | 预扣记录状态语义 |
| domain | `StockDeductOutcome` 枚举 | 表达 Redis 三态，避免把 `Long -1/0/1` 带进业务层 |
| domain.gateway | `StockGateway` | `findById` / `deduct(qty)`（DB 条件更新）/ `restore(qty)` |
| domain.gateway | `StockReservationGateway` | `find` / `findByOrderNo` / `save` / `confirmReserved` / `countByOrderNo` / `releaseIfReserved` |
| domain.gateway | `StockCacheGateway` | `tryDeduct` / `refund`（吞掉异常并记日志，与现状一致） |
| app.executor | `ReserveStockCmdExe` / `ConfirmStockCmdExe` / `ReleaseStockCmdExe` / `GetStockQryExe` | 编排 + 补偿 |
| infrastructure | `RedisStockCacheGatewayImpl`（Lua 脚本）· `StockGatewayImpl` · `StockReservationGatewayImpl` | 技术实现 |

**取舍**：`Stock.hasEnough` 在 `reserveOne` 里做一次前置判定（读到的可用库存不足就直接 `B_STOCK_INSUFFICIENT`，不去动 Redis）。比现状早失败一步，但结果一致（现状是 Lua 扣完再被 DB 条件更新打回并回补），且减少一次无效的 Redis 写。

### D2：payment 的聚合与状态迁移

- `Payment` 聚合：`create(payNo, orderNo, amount, now)` 生成 INIT；`markSuccess()` / `markFailed()` 仅允许从 INIT 迁移，否则抛 `B_PAYMENT_STATUS_INVALID`（新增错误码）
- 幂等判断留在 `PaymentCallbackCmdExe`：非 INIT 直接返回当前 DTO（与现状一致）；CAS 落空不写 outbox
- `PaymentGateway`：`save` / `findByPayNo`（空 payNo 返回 null）/ `updateStatus(payNo, from, to)` / `findByOrderNo`

### D3：测试策略

- 测试改写为 **Executor 级**（mock Gateway），与 order-service 一致；原 23 个用例的每个场景都保留
- 新增 `gateway impl` 的最小单测（DO ↔ 领域转换、CAS 参数、条件更新）放在各服务 `infrastructure` 包下
- 新增 `ArchitectureTest`：domain 不依赖框架与外层；adapter 不依赖 domain / infrastructure；app 不依赖 infrastructure / MyBatis / Feign；infrastructure 不依赖 adapter / app；`executor.command.*` 以 `CmdExe` 结尾、`executor.query.*` 以 `QryExe` 结尾

## Risks / Trade-offs

- **风险：`Stock.hasEnough` 前置判定与 Lua 判定不一致（Redis 与 DB 漂移）** —— 以 DB 为事实来源，前置判定按 DB 值拒绝，属于期望方向；漂移问题由 M4 对账任务解决
- **风险：改动面覆盖两个服务** —— 缓解：两个服务独立编译/跑测；先 inventory 后 payment，各自 `mvn -pl <svc> -am test` 验证
- **权衡：DTO 类变多（Cmd/Qry/DTO/DO/Converter）** —— 接受，换取层级清晰与可单测

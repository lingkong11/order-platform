# Proposal

## Why

M0 已把 `order-service` 落到 `docs/COLA-SPEC.md` 的分层规范上，并用 `ArchitectureTest` 守住了规则。`inventory-service` 与 `payment-service` 仍是「Controller → ServiceImpl → Mapper」的贫血结构：业务规则（预扣补偿、回调幂等、CAS）与 MyBatis/Redis 细节混在一个类里，与 order-service 风格不一致，后续 M2/M3（并发与故障演练、退款）会在两种风格里扩散。

## What Changes

- `inventory-service` 按 COLA 分包：`adapter / app / domain / infrastructure`
  - 领域：`Stock`（可用库存不变量 `hasEnough`）、`StockReservation`（活跃/终态判断）、`StockDeductOutcome`（Redis 扣减三态）
  - 用例：`ReserveStockCmdExe` / `ConfirmStockCmdExe` / `ReleaseStockCmdExe` / `GetStockQryExe`
  - 网关：`StockGateway`（DB 条件扣减 / 回补）、`StockReservationGateway`（CAS 确认 / 释放）、`StockCacheGateway`（Redis Lua 预扣 / 回补，可降级）
- `payment-service` 按 COLA 分包
  - 领域：`Payment`（只允许从 INIT 迁移）
  - 用例：`CreatePaymentCmdExe` / `PaymentCallbackCmdExe` / `GetPaymentQryExe` / `ListPaymentsByOrderQryExe`
  - 网关：`PaymentGateway`（保存 / 查询 / CAS 更新状态）
- 两个服务各加一个 `ArchitectureTest`（ArchUnit），复用 order-service 的依赖与命名规则
- 清理 `common` 中只被单服务使用的 DTO：`CreatePaymentRequest`、`PaymentResponse`、`StockResponse`（改为各服务 app/dto）
- 行为**不变**：API 路径、错误码、Redis 降级、补偿逻辑保持原样

## Capabilities

### New Capabilities

（无 —— 纯重构，不改外部可观察行为）

### Modified Capabilities

（无）

## Impact

- 代码：`inventory-service`、`payment-service`（全部 main 源码）；`common`（删 3 个 DTO）
- API：无变化
- 数据库：无变化
- 构建：两个服务 pom 增加 test scope 的 `archunit-junit5`
- 新增错误码：`B_PAYMENT_STATUS_INVALID`（用于领域层拒绝非 INIT 迁移）

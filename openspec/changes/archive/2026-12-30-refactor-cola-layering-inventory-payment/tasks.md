# Tasks

## 1. 准备

- [x] 1.1 `inventory-service/pom.xml`、`payment-service/pom.xml` 增加 test scope `com.tngtech.archunit:archunit-junit5`
- [x] 1.2 `common.ErrorCode` 新增 `B_PAYMENT_STATUS_INVALID`

## 2. inventory-service

- [x] 2.1 domain：`Stock`（`hasEnough`）、`StockReservation`、`StockDeductOutcome`
- [x] 2.2 domain.gateway：`StockGateway`、`StockReservationGateway`、`StockCacheGateway`
- [x] 2.3 infrastructure：`StockDO` / `StockReservationDO` + Mapper + GatewayImpl；`RedisStockCacheGatewayImpl`（迁移 Lua 逻辑与 `lua/*.lua` 加载）
- [x] 2.4 app：`ReserveStockCmd`（含 `from(ReserveRequest)`）/ `ReserveStockCmdExe` / `ConfirmStockCmdExe` / `ReleaseStockCmdExe` / `GetStockQryExe` / `StockDTO` / `InventoryServiceI` + impl
- [x] 2.5 adapter：`InventoryController`（改为薄适配）、`GlobalExceptionHandler` 迁移到 `adapter/controller`
- [x] 2.6 删除旧 `controller/ service/ entity/ mapper/`；删除 `common.dto.StockResponse`
- [x] 2.7 测试：Executor 级单测覆盖原 16 个场景 + 领域/网关单测；`ArchitectureTest`

## 3. payment-service

- [x] 3.1 domain：`Payment` 聚合（`create` / `markSuccess` / `markFailed` / `isInit`）
- [x] 3.2 domain.gateway：`PaymentGateway`
- [x] 3.3 infrastructure：`PaymentDO` + `PaymentMapper` + `PaymentConverter` + `PaymentGatewayImpl`；`OutboxRelay` 迁到 `infrastructure/mq`
- [x] 3.4 app：`CreatePaymentCmd` / `PaymentCallbackCmd` / `CreatePaymentCmdExe` / `PaymentCallbackCmdExe` / `GetPaymentQryExe` / `ListPaymentsByOrderQryExe` / `PaymentDTO` / `PaymentAssembler` / `PaymentServiceI` + impl
- [x] 3.5 adapter：`PaymentController`（薄适配）、`GlobalExceptionHandler` 迁移到 `adapter/controller`
- [x] 3.6 删除旧 `controller/ service/ entity/ mapper/ mq/`；删除 `common.dto.CreatePaymentRequest`、`common.dto.PaymentResponse`
- [x] 3.7 测试：Executor 级单测覆盖原 7 个场景 + `PaymentGatewayImpl` 单测；`ArchitectureTest`

## 4. 验证与收尾

- [x] 4.1 `mvn -q test` 全绿（三个服务 + common）
- [x] 4.2 更新 `docs/architecture.md` §7（三个服务均已分层）、`docs/COLA-SPEC.md` 落地状态、`README.md`
- [x] 4.3 归档 change 到 `openspec/changes/archive/YYYY-MM-DD-refactor-cola-layering-inventory-payment/`


---

**完成记录（2026-12-30）**：inventory-service（Stock/StockReservation/StockDeductOutcome + 3 个 CmdExe/1 个 QryExe + RedisStockCacheGatewayImpl）与 payment-service（Payment 聚合 + 2 个 CmdExe/2 个 QryExe）完成 COLA 分层；各加 `ArchitectureTest`（6 条规则）；`common` 删除 `StockResponse` / `CreatePaymentRequest` / `PaymentResponse`，新增错误码 `B_PAYMENT_STATUS_INVALID`。`mvn test` 全绿：129 个用例（common 8 · order 56 · inventory 38 · payment 27）。

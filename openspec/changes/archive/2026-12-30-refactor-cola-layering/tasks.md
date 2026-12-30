# Tasks

## 1. 准备

- [x] 1.1 通读 `docs/COLA-SPEC.md`，把 `order-service` 现有类逐个映射到目标包（产出对照清单，写进 PR 描述）
- [x] 1.2 `order-service/pom.xml` 增加测试依赖 `com.tngtech.archunit:archunit-junit5`（test scope）

## 2. 错误码与异常（先做，影响面大）

- [x] 2.1 `common.ErrorCode` 改为字符串语义码（`B_*` / `S_*`），`getCode()` 返回 `String`
- [x] 2.2 `common.Result` 的 `code` 改为 `String`（成功为 `"0"`）
- [x] 2.3 新增 `common.SysException`；`GlobalExceptionHandler`（三个服务）同步映射与测试断言
- [x] 2.4 跑 `mvn -q test` 全绿（行为不变的前提下完成类型迁移）

## 3. order-service 领域层

- [x] 3.1 `domain/order`：`Order` 聚合（`markPendingPayment` / `markPaid` / `cancel`，非法迁移抛 `BizException`）、`OrderItem`、`Money`
- [x] 3.2 `domain/gateway`：`OrderGateway`、`InventoryGateway`、`IdempotencyGateway` 接口
- [x] 3.3 领域单测：状态迁移合法/非法、金额计算（纯 JUnit，无 Spring）

## 4. order-service 基础设施层

- [x] 4.1 `infrastructure/persistence`：`OrderDO` / `OrderItemDO` / `IdempotentDO`、Mapper、`OrderConverter`、`OrderGatewayImpl`、`IdempotencyGatewayImpl`
- [x] 4.2 `infrastructure/client`：`InventoryFeignClient` + `InventoryGatewayImpl`（Feign 异常翻译为 `SysException`）
- [x] 4.3 `infrastructure/mq`：`OutboxRelay` 迁移到该包

## 5. order-service 应用层

- [x] 5.1 `app/dto`：`CreateOrderCmd`、`OrderDTO`、`OrderAssembler`
- [x] 5.2 `app/executor/command`：`CreateOrderCmdExe`、`CancelOrderCmdExe`、`HandleOrderTimeoutCmdExe`、`HandleOrderPaidCmdExe`
- [x] 5.3 `app/executor/query`：`GetOrderQryExe`、`ListOrdersQryExe`
- [x] 5.4 `app/OrderServiceI` + `app/impl/OrderServiceImpl`（薄壳委托 Executor）；删除旧 `service/OrderService(Impl)`
- [x] 5.5 Executor 单测：覆盖主流程、幂等冲突、库存不足回补、超时幂等、支付并发分支（mock Gateway）

## 6. order-service 适配层

- [x] 6.1 `adapter/controller/OrderController` 改为接收 Cmd/Qry（方法体 ≤ 3 行，幂等冲突重查保留在 Controller 的 DuplicateKeyException 分支）
- [x] 6.2 `adapter/mq`：`OrderPaidConsumer`、`OrderTimeoutConsumer` 只做反序列化 + 调 CmdExe
- [x] 6.3 `adapter/job`：`OrderTimeoutScanner` 改名 `OrderTimeoutJob`，调 `HandleOrderTimeoutCmdExe`
- [x] 6.4 删除旧的 `entity/`、`mapper/`、`feign/`、`mq/`、`service/` 包

## 7. 架构守护

- [x] 7.1 新增 `ArchitectureTest`（ArchUnit）：依赖规则 + Executor 命名规则（见 design.md D5）
- [x] 7.2 `mvn -q test` 全绿：原有 48 个用例 + 新增领域/Executor/架构测试

## 8. 收尾

- [x] 8.1 更新 `README.md` 与 `docs/architecture.md` 中的包结构说明
- [x] 8.2 `git commit` 并把本 change 归档到 `openspec/changes/archive/2026-12-30-refactor-cola-layering/`


---

**完成记录（2026-12-30）**：order-service 已完成 COLA 分层重构；`mvn test` 全绿（79 个用例，含 6 条 ArchUnit 规则）。inventory-service / payment-service 的同构改造另开 change。

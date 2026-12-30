# Proposal

## Why

当前 `order-service` 是典型的分层贫血写法：`controller` 直接调 `service.impl`，`service.impl` 里混着流程编排、SQL 包装（MyBatis-Plus Lambda）与业务规则，实体类带 `@TableName` 注解。业务行为能跑，但有两个问题：

1. 规则分散在「服务 + SQL + if」里，读代码时需要同时理解 MyBatis 和业务，学习价值打折；
2. 项目定位是「学习沉淀 + 团队协作参考实现」，需要一个**统一的组织规范**（类似阿里 COLA）让新代码有章可循，也让不同的人 / 不同 AI 工具改出来的代码风格一致。

`docs/COLA-SPEC.md` 已经定义了目标规范（分层、CQRS 命名、异常与错误码、迁移映射）。本 change 是把它**落到 `order-service`** 的第一次改造。

## What Changes

- 按 COLA 风格（package 分层）重排 `order-service` 包结构：`adapter / app / domain / infrastructure / config`
- 领域模型落地：`Order` 聚合（充血：`markPaid()` / `cancel()` / 状态机校验）、`Money`、`OrderGateway` / `InventoryGateway` 接口
- 用例拆分为 Executor：`CreateOrderCmdExe`、`CancelOrderCmdExe`、`HandleOrderTimeoutCmdExe`、`HandleOrderPaidCmdExe`、`GetOrderQryExe`、`ListOrdersQryExe`
- 持久化对象与领域对象分离：`OrderDO` + `OrderConverter` + `OrderGatewayImpl`
- 错误码从数值码迁移到字符串语义码（`B_*` / `S_*`），新增 `SysException`
- 新增 ArchUnit 架构测试守住依赖规则与命名
- 行为**不变**：对外 API、状态机、幂等、补偿逻辑保持原样，全部单测（48 个）继续通过

## Capabilities

### New Capabilities

（无 —— 纯重构，不改外部可观察行为）

### Modified Capabilities

（无）

## Impact

- 代码：`order-service`（主要）；`common`（ErrorCode / SysException 字符串码会影响所有服务的引用处）
- API：无变化（路径、请求响应结构不变）
- 数据库：无变化
- 构建：`order-service/pom.xml` 增加测试依赖 `archunit-junit5`
- 后续：`inventory-service` / `payment-service` 的同构改造另开 change

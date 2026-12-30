# Design

## Context

- 目标规范：`docs/COLA-SPEC.md`（分层、CQRS 命名、错误码、迁移映射已定义）
- 现状：`order-service` 有 `controller/OrderController`、`service/OrderService` + `service/impl/OrderServiceImpl`（约 400 行，含创建/取消/超时/支付/查询）、`entity/{OrderEntity,OrderItemEntity,IdempotentEntity}`、`mapper/*`、`feign/InventoryClient`、`mq/{OrderPaidConsumer,OrderTimeoutConsumer,OrderTimeoutScanner,OutboxRelay}`
- 约束：只改 `order-service` + `common` 的错误码类型；48 个现有测试必须全绿；不引新运行时依赖（ArchUnit 只加 test scope）

## Goals / Non-Goals

**Goals:**

- `order-service` 的分层、命名符合 `docs/COLA-SPEC.md`
- 领域对象可脱离 Spring 单测（`new Order(...)` / `order.cancel()`）
- 用例入口唯一（Executor），Controller ≤ 3 行
- 架构规则由 `ArchitectureTest` 自动守护

**Non-Goals:**

- 不改行为、不改 API、不改表结构
- 不改 `inventory-service` / `payment-service`（另一个 change）
- 不拆 `common` 里的 Outbox / 消费幂等基础设施

## Decisions

### D1：以「order 聚合」为界拆分 `OrderServiceImpl`

`OrderServiceImpl` 按用例拆为 6 个 Executor：

| 现有方法 | 目标 Executor |
| --- | --- |
| `createOrder` / `findByIdempotentKey` | `CreateOrderCmdExe`（幂等冲突重查仍在 controller 层捕获 DuplicateKeyException） |
| `getByOrderNo` | `GetOrderQryExe` |
| `listByUser` | `ListOrdersQryExe` |
| `cancel` | `CancelOrderCmdExe` |
| `handleTimeout` | `HandleOrderTimeoutCmdExe` |
| `handlePaid` | `HandleOrderPaidCmdExe` |

`OrderServiceI` / `OrderServiceImpl` 保留为薄壳（委托 Executor），保证 MQ / Job 等调用方不需要感知用例拆分细节。

### D2：领域对象建模范围（本次最小集）

- `Order`：id、orderNo、userId、totalAmount(Money)、status(OrderStatus)、expireAt、createdAt；行为：`markPendingPayment()`、`markPaid()`、`cancel()`（内部用 `OrderStatus.canTransitionTo` 校验，非法抛 `BizException`）
- `OrderItem`：skuId、skuName、price(Money)、qty
- 状态推进仍由 SQL 条件更新保证并发安全（CAS），聚合方法负责「合法性判断」，Gateway 负责「条件更新 + 影响行数判定」
- `IdempotentEntity` 属于技术实现，不下沉到 domain（仍留在 infrastructure/persistence，供 `CreateOrderCmdExe` 通过一个 `IdempotencyGateway` 使用）

### D3：Gateway 边界

| Gateway 接口（domain） | 实现（infrastructure） | 说明 |
| --- | --- | --- |
| `OrderGateway` | `OrderGatewayImpl` + `OrderMapper` | save / findByOrderNo / updateStatusCas / listByUser |
| `InventoryGateway` | `InventoryGatewayImpl` + `InventoryFeignClient` | reserve / confirm / release；把 `FeignException` 翻译成 `SysException` |

### D4：错误码类型切换（`int` → `String`）

- `ErrorCode` 改为 `B_ORDER_NOT_FOUND("B_ORDER_NOT_FOUND", "订单不存在")` 形式，`getCode()` 返回 `String`
- 影响：`Result.code` 从 `int` 变 `String`（`"0"` 表示成功）；`GlobalExceptionHandler`、测试断言同步修改
- 备选方案：保留 `int` 只改枚举命名 —— 否决，与 COLA `B_*` 约定不一致且以后难扩展

### D5：ArchUnit 规则（order-service 测试）

1. `adapter..` 只能依赖 `app..`（以及 common / java / spring web 等）
2. `app..` 只能依赖 `domain..`（以及 common），不能依赖 `infrastructure..` 或 MyBatis / Feign 包
3. `domain..` 不依赖 `org.springframework..`、`org.apache.ibatis..`、`com.baomidou..`、`feign..`
4. `infrastructure..` 不依赖 `adapter..`
5. 类名规则：`..app.executor.command..` 下的类名以 `CmdExe` 结尾；`..app.executor.query..` 以 `QryExe` 结尾

## Risks / Trade-offs

- **风险：改包结构时漏改引用导致编译失败** —— 缓解：一次性搬完并跑 `mvn test`；失败就回退该文件
- **风险：`Result.code` 改 String 牵连所有模块** —— 缓解：先改 `common` + 三个服务的 GlobalExceptionHandler + 测试断言，编译通过后再重构包结构
- **权衡：新增 DO / Converter 样板代码** —— 接受，这是「领域模型与持久化解耦」的代价；后续可在 `inventory` / `payment` 复用同一套转换风格
- **权衡：不引入 MapStruct** —— 手写 Converter，转换逻辑可见（学习价值），也避免注解处理器

# 实现规范（COLA 风格分层）· v1.0

> 参考：**alibaba/COLA v5**（Clean Object-Oriented and Layered Architecture，Java 17 / Spring Boot 3.x）
> 官方仓库结构：`cola-archetype-web`（adapter / app / client / domain / infrastructure / start 多模块）与 `cola-archetype-light`（单模块内 `adapter / application / domain / infrastructure` 分包）。
> 本项目是**单服务多模块微服务**，采用 **package 分层**（archetype-light 思路）落在每个微服务模块内部，跨服务契约留在 `common`。

---

## 0. 怎么用这份规范

- 写新代码前贴一遍「§9 PR 自检清单」。
- 规范和代码冲突时：先改规范（提 ADR），再改代码；不允许「这次先这样」。
- 规范落地进度见 §8 迁移映射（M0 里程碑完成时全部生效）。

---

## 1. 分层与包结构

以 `order-service` 为例（其它服务同构）：

```
com.lion.orderplatform.order
├── adapter/                        # 入站适配层：只做协议转换 + 参数校验 + 调用 app
│   ├── controller/                 # REST Controller（@RestController），返回 Result<T>
│   ├── mq/                         # RocketMQ Listener：解析消息 → 调 Cmd/Exe
│   └── job/                        # 定时任务（超时扫描等）：调 Cmd/Exe
│
├── app/                            # 应用层：用例编排（一个用例 = 一个 Executor）
│   ├── OrderServiceI.java          # 对外应用服务接口（可选，等价于 COLA 的 CustomerServiceI）
│   ├── impl/OrderServiceImpl.java  # 薄壳：委托给 Executor，不写业务逻辑
│   ├── executor/
│   │   ├── command/                # CreateOrderCmdExe / CancelOrderCmdExe / ...
│   │   └── query/                  # GetOrderQryExe / ...
│   └── dto/                        # Cmd / Qry / DTO / Assembler（服务内部）
│       ├── CreateOrderCmd.java
│       ├── OrderDTO.java
│       └── OrderAssembler.java     # Domain ↔ DTO 转换
│
├── domain/                         # 领域层：纯 Java，不依赖 Spring / MyBatis / Feign
│   ├── order/                      # 聚合：Order（聚合根）、OrderItem、Money、OrderStatus、OrderDomainService
│   ├── gateway/                    # 仓储 / 外部能力的接口（OrderGateway、InventoryGateway）
│   └── event/                      # 领域事件（OrderCreatedEvent、OrderPaidEvent...）
│
├── infrastructure/                 # 基础设施层：实现 domain 定义的接口
│   ├── persistence/                # OrderDO、OrderMapper、OrderGatewayImpl、OrderConverter
│   ├── client/                     # InventoryFeignClient（实现 InventoryGateway）、Feign 配置
│   ├── mq/                         # Producer / OutboxRelay
│   └── redis/                      # Redis 适配
│
└── config/                         # Spring 配置（MyBatis-Plus、属性绑定等）
```

### 1.1 依赖规则（架构约束，M0 用 ArchUnit 写死）

| 从 \ 到 | adapter | app | domain | infrastructure |
| --- | :---: | :---: | :---: | :---: |
| **adapter** | — | ✅ 只能调 AppService/Executor | ❌ | ❌ |
| **app** | ❌ | — | ✅ | ❌（走 domain 的 Gateway 接口） |
| **domain** | ❌ | ❌ | — | ❌（只定义接口，实现靠注入） |
| **infrastructure** | ❌ | ❌ | ✅ 实现 Gateway 接口 | — |

补充：

1. **domain 不得出现 Spring / MyBatis / Feign / Jackson 注解**（纯净的领域模型，可以直接 new 出来做单测）。
2. **adapter 不得注入 Mapper / GatewayImpl**；需要数据就调 app。
3. **app 不得直接注入 Mapper / FeignClient**，只能依赖 domain 的 Gateway 接口（`@Autowired` 注入的是接口，实现由 Spring 装配）。
4. **`common` 模块**只放跨服务契约与基础设施：Feign DTO、MQ 事件、`Result`、`ErrorCode`、`BizException`、Outbox、Snowflake。**不放业务逻辑**。

### 1.2 跨服务对象放哪

| 对象 | 位置 | 原因 |
| --- | --- | --- |
| 对外 HTTP 请求/响应（如 `CreateOrderCmd`、`OrderDTO`） | 各服务 `app/dto` | 服务私有 |
| Feign 接口与它的 DTO（`ReserveStockRequest` 等） | `common/dto` | 是服务之间的契约，双方共享 |
| MQ 事件（`OrderPaidMessage` 等） | `common/dto` | 生产者/消费者共享 |
| 枚举（`OrderStatus` 等） | `common/enums` | 跨服务共享状态定义 |
| 领域实体（`Order`） | `domain/order` | 服务私有，不共享 |

---

## 2. CQRS：命令与查询

一个「用例」= 一个 Executor。**Command 改状态，Query 只读**，不混用。

| 类型 | 类名 | 位置 | 返回 | 说明 |
| --- | --- | --- | --- | --- |
| 命令对象 | `XxxCmd` | `app/dto` | — | 用 jakarta validation 注解声明校验（`@NotBlank` 等） |
| 命令执行器 | `XxxCmdExe` | `app/executor/command` | `Result<Void>` 或 `Result<XxxDTO>` | `@Component`，方法 `execute(XxxCmd cmd)` |
| 查询对象 | `XxxQry` | `app/dto` | — | 无副作用 |
| 查询执行器 | `XxxQryExe` | `app/executor/query` | `Result<XxxDTO>` / `Result<List<XxxDTO>>` | 只读，不加 `@Transactional` |
| 应用服务 | `XxxServiceI` + `XxxServiceImpl` | `app` | 同 Executor | **薄壳**：只做方法转发，不写 if/业务规则 |

### 2.1 Executor 的职责（唯一放用例流程的地方）

```java
@Component
public class CreateOrderCmdExe {

    private final OrderGateway orderGateway;
    private final InventoryGateway inventoryGateway;
    private final OrderAssembler orderAssembler;

    @Transactional
    public Result<OrderDTO> execute(CreateOrderCmd cmd) {
        // 1. 参数/业务前置校验（抛 BizException）
        // 2. 调用领域对象完成核心逻辑（Order.create(...)、order.markPaid() ...）
        // 3. 通过 Gateway 持久化 / 调用外部
        // 4. 返回 DTO
    }
}
```

- 一个 `CmdExe` 只做**一件事**；流程超过 ~30 行说明领域逻辑没下沉，应移到 `domain`。
- `@Transactional` **只**出现在 CmdExe（或 AppService 的写方法上）；Controller 不加事务。
- Executor 不直接被 Controller 之外的层调用（MQ Listener / Job 也可以调 Executor —— 它们也是入站适配）。

### 2.2 Controller 规范

```java
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final CreateOrderCmdExe createOrderCmdExe;
    private final GetOrderQryExe getOrderQryExe;

    @PostMapping
    public Result<OrderDTO> create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                   @Valid @RequestBody CreateOrderCmd cmd) {
        cmd.setIdempotencyKey(idempotencyKey);
        return createOrderCmdExe.execute(cmd);
    }

    @GetMapping("/{orderNo}")
    public Result<OrderDTO> get(@PathVariable String orderNo) {
        return getOrderQryExe.execute(new GetOrderQry(orderNo));
    }
}
```

- Controller 方法体 **≤ 3 行**（改 header、组 Qry、调 Exe）。
- 不在 Controller 里 catch 业务异常（统一交给 `GlobalExceptionHandler`）。
- 返回 `Result<T>`（见 §3）。

---

## 3. 返回结构与异常

### 3.1 统一返回 `Result<T>`

沿用 `common.Result<T>(String code, String message, T data)`，`code = "0"` 成功（已在 M0 完成字符串化）。与 COLA 的对应关系：

| COLA | 本项目 |
| --- | --- |
| `Response.buildSuccess()` | `Result.ok()` |
| `SingleResponse<T>` | `Result.ok(data)` |
| `MultiResponse<T>` | `Result.ok(List<T>)` |
| `PageResponse<T>` | `Result.ok(PageResult<T>)`（新增，含 `total / page / size / list`） |
| `Response.buildFailure(errCode, msg)` | `Result.fail(code, msg)` |

### 3.2 异常体系

| 异常 | 用途 | HTTP | 谁抛 |
| --- | --- | --- | --- |
| `BizException(ErrorCode)` | 预期内的业务拒绝（库存不足、状态非法…） | 400 / 409 | domain / app |
| `SysException`（新增） | 系统故障（依赖不可用、数据异常…） | 500 | infrastructure / app |
| 其它异常 | 兜底 | 500 | 由 `GlobalExceptionHandler` 统一记录 ERROR 日志 |

- `GlobalExceptionHandler` 放在 `adapter/controller`，每个服务一份（或后续抽到 common 的 `web` 包）。
- 禁止在业务代码里 `return Result.fail(...)` 表示失败——要么正常返回、要么抛异常。
- 消息内容用**用户可读**的中文/英文句子；英文错误码只用于日志与排查。

### 3.3 错误码规范

采用 COLA 风格**字符串语义码**：`B_<域>_<原因>`（业务）/ `S_<域>_<原因>`（系统），例：

```java
public enum ErrorCode {
    B_ORDER_NOT_FOUND("B_ORDER_NOT_FOUND", "订单不存在"),
    B_ORDER_STATUS_INVALID("B_ORDER_STATUS_INVALID", "订单状态不允许该操作"),
    B_STOCK_INSUFFICIENT("B_STOCK_INSUFFICIENT", "库存不足"),
    S_DEPENDENCY_UNAVAILABLE("S_DEPENDENCY_UNAVAILABLE", "下游服务不可用"),
    ...
}
```

- 新增错误码：先查有没有可复用的，避免一词多码。
- 错误码一经发布不删不改名（只能新增）。
- ✅ 已于 M0 完成：数值码 → 字符串语义码。

---

## 4. 领域层规范

### 4.1 聚合与实体（充血模型）

- **状态流转必须在聚合内部完成**：`order.pay()`、`order.cancel(reason)`、`order.ship()`，方法内用 `OrderStatus.canTransitionTo(target)` 校验合法性，非法时抛 `BizException(B_ORDER_STATUS_INVALID)`。
- **聚合根是唯一入口**：外部不直接改 `OrderItem`，要通过 `order.addItem(...)`。
- **值对象**：`Money(long cents)`、`OrderNo`，不可变；金额只做整数运算。
- **DO ≠ Entity**：`OrderDO` 是表映射（`infrastructure/persistence`，带 `@TableName`），`Order` 是领域对象（`domain/order`，无持久化注解）；两者用 `OrderConverter` 手写转换（不用 MapStruct，转成什么样一眼看得见）。
- 聚合对象**只在 domain 创建**：`Order.create(...)` 工厂方法内部赋值 id/orderNo/状态初值/时间戳。

### 4.2 Gateway（仓储 / 外部能力接口）

- 接口在 `domain/gateway`，**只声明领域语言的方法**：`OrderGateway.save(Order)`、`OrderGateway.findByOrderNo(OrderNo)`、`InventoryGateway.reserve(orderNo, items)`。
- 实现在 `infrastructure`：`OrderGatewayImpl` 注入 `OrderMapper` + `OrderConverter`。
- Gateway **不暴露 DO / Mapper / Feign DTO**（返回领域对象）。
- 跨服务调用失败重试/熔断/兜底逻辑放在 GatewayImpl 内部（infrastructure 关注技术复杂度）。

### 4.3 领域事件

- 事件类放 `domain/event`（或 `common/dto`，若跨服务消费）。
- 发布方式：聚合在业务方法里收集事件 → `CmdExe` 在同一事务里写入 `t_outbox`（`OutboxService`）→ `OutboxRelay` 异步投递。
- 事件命名：过去式 `OrderCreatedEvent` / `OrderPaidEvent`；字段含 `messageId`（用于消费幂等）。

### 4.4 领域服务

- 只有当逻辑**跨聚合**或**需要外部领域能力**时才建 `XxxDomainService`（例：价格计算 `PriceCalculator` 属于领域服务）。
- 单个聚合内的逻辑不要做成 DomainService（那是贫血模型的坏味道）。

---

## 5. 基础设施层规范

| 关注点 | 约定 |
| --- | --- |
| 持久化 | MyBatis-Plus：`XxxDO`（`@TableName`）+ `XxxMapper extends BaseMapper<XxxDO>`，放 `infrastructure/persistence`；SQL 复杂查询写 XML 或 `@Select`，禁止 `SELECT *` |
| 远程调用 | Feign 接口 `infrastructure/client/XxxFeignClient`，配合 `GatewayImpl` 做重试/降级/异常翻译（FeignException → `BizException` 或 `SysException`） |
| 消息 | 发送走 `OutboxService`（业务事务内写表）；Listener 在 `adapter/mq`，只做反序列化与调用 Executor |
| 缓存 | `infrastructure/redis`，key 命名 `order:{biz}:{id}`，TTL 必须显式设置；Redis 失败要能降级（参照 inventory 的 Lua + DB 双保险） |
| 事务 | 只在 app 层（CmdExe）；`@Transactional(rollbackFor = Exception.class)`；不在 domain 加注解 |
| 配置 | `@ConfigurationProperties` 绑定 `config/XxxProperties`，不在业务代码里散落 `@Value` |

---

## 6. 命名规范一览

| 类别 | 规则 | 示例 |
| --- | --- | --- |
| 命令 | `XxxCmd` | `CreateOrderCmd` |
| 命令执行器 | `XxxCmdExe` | `CreateOrderCmdExe` |
| 查询 | `XxxQry` | `GetOrderQry` |
| 查询执行器 | `XxxQryExe` | `GetOrderQryExe` |
| 应用服务 | `XxxServiceI` / `XxxServiceImpl` | `OrderServiceI` / `OrderServiceImpl` |
| 领域实体 | 名词，无后缀 | `Order` / `OrderItem` / `Money` |
| 数据对象 | `XxxDO` | `OrderDO` |
| 转换器 | `XxxConverter`（DO↔Entity）/ `XxxAssembler`（Entity↔DTO） | `OrderConverter` / `OrderAssembler` |
| 网关接口 | `XxxGateway` | `OrderGateway` / `InventoryGateway` |
| 网关实现 | `XxxGatewayImpl` | `OrderGatewayImpl` |
| 领域事件 | `XxxEvent`（过去式） | `OrderPaidEvent` |
| 消息消费者 | `XxxConsumer` | `OrderPaidConsumer` |
| 定时任务 | `XxxJob` | `OrderTimeoutJob` |
| 测试 | `方法名_场景_期望` | `createOrder_duplicateKey_returnsSameOrder` |

---

## 7. 测试与日志规范

### 7.1 测试分层

| 测试类型 | 测什么 | 工具 |
| --- | --- | --- |
| 领域单测 | 聚合状态机、Money、Calculator —— **不 mock、不启容器** | JUnit 5 |
| Executor 单测 | 用例流程、补偿分支、幂等分支 —— mock Gateway | JUnit 5 + Mockito |
| Controller 测试 | 路由、参数校验、异常映射 | `@WebMvcTest` 或 MockMvc |
| 集成测试 | 真实 Spring 上下文 + H2（无 Docker 环境）/ Testcontainers（有 Docker 时） | Spring Boot Test |
| 并发 / 故障测试 | 同 key 并发、超卖、消息重复、依赖失败 | JUnit + `CountDownLatch`，后续见 DESIGN.md §6 |

- 测试类与被测类同包；`@Nested` 按方法分组，`@DisplayName` 写中文业务语言。

### 7.2 日志

- 格式：`log.info("[Order] created orderNo={} userId={}", ...)`；方括号标模块。
- 关键节点必须打：下单、状态流转、补偿/回滚、消息投递失败、定时任务扫描数量。
- 禁止：`System.out`、打印完整对象/大集合、打印敏感信息。
- 异常日志带上下文：`log.error("[Order] confirm stock failed orderNo={}", orderNo, e)`。

---

## 8. 存量代码迁移映射（M0 里程碑）

> 原则：**只动结构不动行为**，每一步都跑全量测试；全部完成后再开新功能。

| 现状（v3.0 代码） | 目标（本规范） |
| --- | --- |
| `controller/OrderController` | `adapter/controller/OrderController`（接收 Cmd/Qry，方法体 ≤3 行） |
| `service/OrderService` + `service/impl/OrderServiceImpl` | `app/OrderServiceI` + `app/impl/OrderServiceImpl`（薄壳） + `app/executor/command/*CmdExe` + `app/executor/query/*QryExe` |
| `entity/OrderEntity`（`@TableName`） | `domain/order/Order`（聚合根，无持久化注解） + `infrastructure/persistence/OrderDO` |
| `mapper/OrderMapper` | `infrastructure/persistence/OrderMapper` |
| `feign/InventoryClient` | `infrastructure/client/InventoryFeignClient` + `domain/gateway/InventoryGateway`（接口） |
| `mq/OrderPaidConsumer` | `adapter/mq/OrderPaidConsumer`（只解析消息，调 `HandleOrderPaidCmdExe`） |
| `mq/OrderTimeoutConsumer` | `adapter/mq/OrderTimeoutConsumer` → `HandleOrderTimeoutCmdExe` |
| `mq/OrderTimeoutScanner` | `adapter/job/OrderTimeoutJob` → 调同一个 `HandleOrderTimeoutCmdExe` |
| `mq/OutboxRelay` | `infrastructure/mq/OutboxRelay` |
| `common/dto/CreateOrderRequest`、`OrderResponse` | `app/dto/CreateOrderCmd`、`OrderDTO`（Feign/MQ 跨服务 DTO 留 `common/dto` 不动） |
| `common/ErrorCode`（数值码） | 字符串语义码 `B_*` / `S_*`（`ErrorCode.getCode()` 改 `String`） |
| `common/BizException` | 保留；新增 `SysException` |
| 无 `OrderDomainService` / 无领域事件类 | 按 §4 补充（本阶段可只加 `Order` 聚合的 `pay()`/`cancel()` 方法） |
| 无 `ArchUnit` | 新增 `ArchitectureTest`：依赖规则见表 §1.1，命名规则 `*CmdExe` 必须在 `..executor.command..` |

**落地顺序**：① order-service 结构调整（✅ 2026-12-30，见 `openspec/changes/archive/2026-12-30-refactor-cola-layering/`）→ ② inventory / payment 同样处理（✅ 2026-12-30，见 `openspec/changes/archive/2026-12-30-refactor-cola-layering-inventory-payment/`）→ ③ 三个服务各加 `ArchitectureTest` 并修到全绿（✅ 共 18 条规则）→ ④ 更新 README / architecture.md 的包结构说明（✅）。

---

## 9. PR 自检清单

- [ ] 新用例是一个 `XxxCmdExe` 或 `XxxQryExe`，放在正确包下；Controller 只是转发
- [ ] `@Transactional` 只在 app 层；domain 无 Spring 注解
- [ ] 状态变更通过聚合方法（`order.pay()`），非法迁移抛 `BizException`
- [ ] 跨服务调用经 Gateway 接口，不直接注入 FeignClient
- [ ] 返回 `Result<T>`，业务失败抛异常而非返回 fail
- [ ] 新增错误码遵循 `B_*` / `S_*` 命名，不修改/删除已有码
- [ ] 新表/新字段有索引说明；金额用 `long` 分
- [ ] 单元测试覆盖主路径 + 至少一个失败/并发分支，命名 `方法_场景_期望`
- [ ] 日志带业务单号；无 `System.out`、无敏感信息
- [ ] 文档（`.md` / 注释）同步更新

---

## 10. 与 COLA 的对照（我们用了什么、没用什么）

| COLA | 本项目 | 说明 |
| --- | --- | --- |
| 四层：adapter / app / domain / infrastructure | ✅ 同构（包内分层） | 采用 `archetype-light` 的单模块分包思路，适配微服务多模块 |
| client 模块（api + dto） | 跨服务契约放 `common`；服务内 Cmd/Qry 放 `app/dto` | 避免额外模块 |
| `cola-component-dto`（Response/SingleResponse…） | 自研 `common.Result<T>`（风格等价） | 见 ADR-002 |
| `cola-component-exception`（BizException / SysException） | `common.BizException` + 新增 `SysException` | 简单直接 |
| `cola-component-catchlog-starter`（`@CatchAndLog`） | 各服务 `adapter` 里的 `GlobalExceptionHandler` | 不引组件，异常映射集中可读 |
| `cola-component-extension-starter`（扩展点） | 暂不引入，需要时用策略接口 + Spring 注入 | 支付渠道等扩展场景再加 |
| `cola-component-statemachine` | 自研 `OrderStatus.canTransitionTo` | 为了学习状态机原理，刻意不用现成组件 |
| `cola-component-domain-starter` | 纯 Java 聚合，不用 Spring 托管实体 | 领域模型可 new |
| `cola-component-test-container` / `unittest` | JUnit 5 + Mockito + H2 | 现有测试体系已覆盖 |

### ADR-001：为什么不直接引入 `com.alibaba.cola:*` 依赖

1. COLA 的组件大多是薄封装（DTO、异常、日志切面），核心价值在**分层与命名规范**，而不是 jar 包；
2. 自建实现可以对着源码学习（比如 `@CatchAndLog` 就是 AOP + 统一返回封装），符合本项目「学习沉淀」定位；
3. 减少对第三方库版本（Spring Boot 3.x 适配）的耦合；
4. 后续若要迁移到官方组件，规范不变，只需替换 `common` 里的类。

### ADR-002：为什么保留 `Result<T>` 而不换成 `SingleResponse/MultiResponse`

1. 测试与前端/脚本都按 `{code, message, data}` 解析，保留结构改造成本低；
2. `Result<T>` 与 COLA 的 `SingleResponse` 语义一一对应（§3.1 表），不影响规范理解；
3. 需要分页时补 `PageResult<T>` 即可。

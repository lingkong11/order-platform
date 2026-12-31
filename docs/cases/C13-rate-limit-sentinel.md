# C13 入口限流（Sentinel 进程内规则）

## 场景（业务里发生了什么）

大促开场 0 点，脚本 / 羊毛党 / 正常用户的请求在同一秒涌向下单接口。下单不是纯读：每条请求要写 5 张表（订单、明细、状态流水、Outbox、幂等键），还要同步调用库存预扣。数据库连接池只有几十个连接，一瞬间打满后**所有人**都超时——包括本来只是想正常买一单的用户。更糟的是：被限流丢掉的请求如果真的走到了入库，会白占库存、白占幂等键。

## 问题（为什么会坏）

- 不限流：入口 QPS 无上限，后端连接池 / 库存热点 / DB 写入被打满，故障从「慢」变成「雪崩」；
- 在下单逻辑**内部**（例如预扣库存之后）才限流：请求已经占了幂等键、甚至已经占了库存，再拒绝就得补偿；
- 用固定窗口计数器限流：窗口边界前后各放一批（临界突刺 2× 阈值）；
- 多实例部署下把规则写在配置里各实例自己算：单机阈值 × 实例数 ≠ 全局阈值；
- 被限流没有指标：出问题时分不清「限流生效了」还是「服务挂了」。

## 方案对比

| 方案 | 做法 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| ① Nginx / 网关层限流 | 按 IP / 路由 `limit_req` | 离用户近，不消耗应用资源 | 粒度粗（按 IP 容易被 NAT 误杀）；拿不到业务维度（用户等级、活动） | 做第一道粗筛可以，不替代业务限流 |
| ② 应用层进程内限流（Sentinel `sentinel-core`） | 每个实例独立 QPS 阈值，快速失败 | 零外部依赖、毫秒级判定、规则可编程 | 阈值是「单实例」的，集群总阈值 = 单机阈值 × 实例数 | ✅ 本项目采用（学习成本最低、能讲清限流原理） |
| ③ Sentinel 集群流控 | 独立 token server 统一发令牌 | 全局精确阈值 | 多一个中心组件，token server 自己要高可用 | 留作扩展（见边界） |
| ④ 队列削峰 | 请求写 MQ 异步下单 | 吸收峰值 | 下单要同步返回库存不足，不适合纯异步 | 不采用 |

限流算法选的是 Sentinel 默认的**滑动窗口计数**（`controlBehavior = DEFAULT`，快速失败），不是令牌桶排队：下单接口宁可立刻告诉用户「稍后再试」（429），也不要让请求在服务端排队占着线程。

## 实现

- **限流器**：`adapter/ratelimit/CreateOrderRateLimiter`（适配层），资源名 `order:create`，`FLOW_GRADE_QPS`，阈值来自 `order.rate-limit.create-qps`（默认 100）。
  - `tryAcquire()` → `SphU.entry(resource)`，`BlockException` → `false`（快速失败）；
  - 规则用 `FlowRuleManager.loadRules` 注册。**坑**：它是整体替换而不是追加，多个资源各自 `loadRules` 会互相覆盖——所以按资源名合并后写入（`register()`），保证同时配置多个限流器时互不干扰。
- **接入点**：`OrderController.create` 的**第一行**——在设幂等键、调 `orderService.createOrder`（进事务、扣库存）之前。被限流时抛 `BizException(B_RATE_LIMITED)`，`GlobalExceptionHandler` 把该错误码映射为 **HTTP 429**，并打点 `biz.errors{code=B_RATE_LIMITED}`。
- **打点**：被限流时 `order.create{result="rate_limited"}` +1，与 `created` / `idempotent_replay` 分开，告警可以直接看「限流比例」。
- **错误码**：`ErrorCode.B_RATE_LIMITED`（`B_ORDER_RATE_LIMITED` 语义，统一 `B_` 前缀、HTTP 状态由异常处理器决定）。

## 验证

```bash
mvn -pl order-service -am test -Dtest=CreateOrderRateLimiterTest,OrderControllerTest -Dsurefire.failIfNoSpecifiedTests=false
```

| 用例 | 结果 |
| --- | --- |
| QPS=100，连续 10 次 `tryAcquire()` 全放行 | ✅ `withinLimit_passes` |
| QPS=1，200ms 内循环调用：首请求放行，随后被拒（滑动窗口 1s 内最多 1 次，跨秒边界最多 2 次） | ✅ `overLimit_blocks` |
| 资源隔离：紧阈值资源被限流时，另一个资源名不受影响（验证「按资源合并规则」正确） | ✅ `rulesAreScopedByResource` |
| Controller：限流命中 → 抛 `B_RATE_LIMITED`、不调用下单服务、不出现 `order.create{result=created}` 计数、`rate_limited` 计数 = 1 | ✅ `OrderControllerTest.create_rateLimited` |
| 阈值内正常下单 | ✅ `OrderControllerTest.create_recordsMetrics` |
| 限流 → HTTP 429 的映射 | ✅ `GlobalExceptionHandler` 分支（按错误码判定） |
| 真实压测下 429 比例 | ⏳ 需 k6 + Docker，见 `docs/perf.md §4.2`（本机未执行） |

> 踩坑记录：第一版测试直接 `new CreateOrderRateLimiter(1)`，而 Sentinel 的规则和统计节点是 **JVM 级全局静态**的——前一个用例用同一资源名跑过 10 次通过后，计数还在窗口里，导致「首请求应该放行」失败。修法是给限流器加 `forResource(name, qps)` 测试工厂，每个用例一个随机资源名；同时发现 `loadRules` 覆盖的问题，改成按资源合并。**这两个都是真实会发生在生产的问题**（多个接口共用 Sentinel 时规则互相覆盖）。

## 边界（不适用的场景、代价）

- **单机阈值**：默认 100 QPS 是「每个 order-service 实例」的阈值；起 3 个实例集群总阈值就变成 300。需要全局精确阈值时用 Sentinel 集群流控（方案③）或把阈值调到 `总阈值 / 实例数`。
- 只限了**下单**接口：支付回调、库存查询、退款等还没有各自的规则；回调这种「渠道会重试」的接口尤其要想清楚限流后渠道会不会把正常回调丢掉（一般渠道侧有重试，但重试风暴也是风险）。
- 限流是**丢请求**不是**排队**：用户体验是「请稍后重试」，没有重试引导与退避提示（前端应配合 429 做 1 次退避重试）。
- Sentinel 规则是启动时加载的静态规则：没有接 dashboard，无法运行时热改；生产化需要接 Nacos 数据源 + Sentinel dashboard。
- 限流保护的是「入口 QPS」，不保护「同一个用户 1 秒下 50 单」（这是业务风控/幂等要解决的，不是限流）。

## 思考题

1. 为什么把限流放在 Controller 第一行，而不是放在 `orderService.createOrder` 里或预扣库存之后？
2. 单机 100 QPS × 3 实例，和集群 300 QPS 有什么区别？在什么情况下这个区别会造成事故？
3. 如果被限流的是**支付回调**接口，应该选快速失败还是「排队 + 稍后重试」？为什么？

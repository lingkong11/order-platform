# Design

## Context

- 单测已覆盖分支逻辑（Mockito），但并发仲裁依赖数据库约束/条件更新的原子性，必须用真实数据库验证
- 本机无 Docker daemon（不能跑 MySQL / Redis / RocketMQ 容器）
- MyBatis-Plus 的 `SqlSessionTemplate` 会加入 Spring 事务同步；`TransactionTemplate` + `DataSourceTransactionManager` 可以**不启动 Spring 容器**就获得真实事务语义（提交/回滚/连接绑定）

## Goals / Non-Goals

**Goals**

- 用 H2（`MODE=MySQL`）+ 真实 Mapper + 真实事务，复现并发与故障场景
- 修复 Redis 异常不降级的行为缺口
- 每个场景可一条命令复现（`mvn test`），文档记录实测数字

**Non-Goals**

- 不引入 Testcontainers（无 Docker）
- 不做跨服务集成测试（服务间用内存假实现：`FakeInventoryGateway` 等）
- 不改表结构、不改 API

## Decisions

### D1：H2 测试夹具（`testsupport/H2Db`）

- 连接串 `jdbc:h2:mem:<name>;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000`
- `MybatisSqlSessionFactoryBean` + `SqlSessionTemplate` + `TransactionTemplate(DataSourceTransactionManager)`
- `inTx(...)` 提供与 `@Transactional` 等价的事务边界（异常回滚）；`count(sql)` / `sql(...)` 做断言与造数
- 建表脚本 `src/test/resources/h2/schema.sql` 是 `docker/mysql/init.sql` 的 H2 兼容子集（去掉 `ENGINE`/`COMMENT`）；各服务只放自己用到的表
- **为什么不复用 MyBatis-Plus 的 lambda 元数据缓存**：测试会在同一 JVM 跑多个用例，`TableInfoHelper` 全局缓存幂等，无需清理

### D2：并发断言设计

| 场景 | 断言 |
| --- | --- |
| 同 key 并发下单（32 线程） | `t_order` 恰 1 行；`t_idempotent` 恰 1 行；成功响应返回同一 `orderNo`；失败响应是 `B_IDEMPOTENT_CONFLICT`；fake 库存净占用 = 1（回滚触发补偿 `release`） |
| 库存并发（50 线程 × qty 1，库存 10） | 成功恰 10；`t_stock.available_stock=0`；`t_stock_reservation` 恰 10 行；无负数 |
| 支付 vs 超时（并发竞态，重复 10 轮） | 每轮订单终态 ∈ {PAID, CANCELLED} 且二者互斥；fake 库存 confirm/release 只发生一次 |
| 支付回调并发（16 线程同 payNo） | `t_payment.status=SUCCESS`；`t_outbox` 中 `ORDER_PAID` 恰 1 行 |
| Outbox 投递失败（MQ 异常） | `retry_count=1`、`status=PENDING`、`next_retry_at` 推后；连续失败 > max-retry → `status=DEAD`；恢复后成功一轮 → `SENT` |

线程收敛用 `CountDownLatch`（start + done）与 `ExecutorService`，超时 30s 防挂死。

### D3：Redis 降级语义

`tryDeduct`：
- `1` → `DEDUCTED`；`0` → `INSUFFICIENT`；`-1`/`null` → `NO_KEY`
- **异常**（连接失败、超时、序列化错误）→ 记 warn 日志 + `NO_KEY`（调用方走 DB 条件更新；DB 是最终事实来源）

权衡：Redis 不可用期间 QPS 退化到 DB 行锁上限，但正确性（不超卖）不破；这是「可用性降级」而非「一致性降级」。

### D4：OutboxRelay 故障注入测试

用 H2 真实 `OutboxMapper` + Mockito mock `RocketMQTemplate`：第一次 `syncSend` 抛异常 → 断言重试字段；随后不再抛 → 断言 `SENT`。`maxRetry` / `baseBackoffSeconds` 用 `ReflectionTestUtils.setField` 注入。

## Risks / Trade-offs

- H2 与 MySQL 在锁/隔离级别细节上不完全一致（H2 默认 READ_COMMITTED，MySQL InnoDB 默认 REPEATABLE_READ）→ 条件更新 + 唯一约束的正确性不依赖隔离级别，结论可迁移；文档中注明
- 并发测试可能偶发不稳定 → 全部使用确定性断言（计数/状态），不依赖时序；单轮耗时 < 5s

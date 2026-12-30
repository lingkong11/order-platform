# C1 幂等下单

## 场景（业务里发生了什么）

用户重复点击 / 客户端超时重试 / 网关重试，同一个「创建订单」请求带着相同的 `Idempotency-Key` 在极短时间内多次到达；如果不去重，会创建多笔订单、占用多份库存。

## 问题（为什么会坏）

- 「先查后插」在并发下有窗口：多个请求同时查到「不存在」，然后各自落单；
- 应用层用锁去重无法跨实例、实例崩溃后锁状态不可靠；
- 只在内存里记 key 会在重启后失效。

## 方案对比

| 方案 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- |
| Redis `SETNX` 幂等键 | 快、TTL 自动过期 | Redis 宕机/过期会丢键；Redis 与 DB 双写不一致 | 只适合做前置快速拦截 |
| DB 唯一索引 `t_idempotent(PK idem_key)` | 强一致、不依赖外部组件 | 冲突时事务回滚、要处理 `DuplicateKeyException` | ✅ 主方案 |
| 预生成订单号做业务唯一键 | 不需要额外表 | 无法识别「同一次请求」与「两个不同请求」 | 辅助 |

## 实现

- `CreateOrderCmdExe`：`Idempotency-Key` 命中 `t_idempotent` 且已有 `result_ref` → 直接返回该订单；未命中 → 落单 → 预扣 → CAS 推进状态 → 写 outbox → **最后**插入 `t_idempotent(idem_key, order_no)`（与业务同事务）。
- 并发时唯一索引裁决：只有一个事务能插入成功；其余在插入处抛 `DuplicateKeyException` → 事务整体回滚（订单、明细、状态流水、outbox 一起撤销）→ `catch (RuntimeException)` 调用 `inventory.release(orderNo)` 补偿本次预扣 → `OrderController` 捕获 `DuplicateKeyException` 后按 key 重查返回首单。
- 同一 key 但上一次请求仍在处理（记录无 `result_ref`）→ `B_IDEMPOTENT_CONFLICT`。

## 验证

```bash
mvn -pl order-service -am test -Dtest=CreateOrderIdempotencyConcurrencyTest
```

- 夹具：H2（`MODE=MySQL`）+ 真实 MyBatis-Plus Mapper + `TransactionTemplate`（真实提交/回滚），库存网关用线程安全内存实现。
- 结果：32 线程同 key 并发 → `t_order = 1`、`t_idempotent = 1`、所有成功响应返回同一 `orderNo`、失败者均为幂等冲突、`t_order_status_log(CREATE) = 1`、库存净占用 = 1（失败者由补偿释放）；8 线程不同 key → 8 单。
- 说明：H2 默认 READ_COMMITTED，MySQL InnoDB 默认 REPEATABLE_READ；本方案正确性依赖唯一索引而不是隔离级别，结论可迁移。

## 边界（不适用的场景、代价）

- `t_idempotent` 无 TTL：key 永不清理由业务方保证唯一（演示用 UUID/雪花）；生产需要异步清理 N 天前的记录，否则表无限增长。
- 幂等记录不校验请求体：同 key 不同请求体也会返回首单结果，调用方需保证 key 与语义绑定。
- 补偿 `inventory.release` 是「尽力而为」（失败只记 warn），最坏情况库存预扣残留，由 M4 对账与超时关单兜底。

## 思考题

1. 如果库存预扣成功但本机在提交事务前崩溃，`inventory.release` 补偿不会执行——如何靠超时关单或对账发现这类悬挂预扣？
2. Redis 前置拦截 + DB 唯一索引双保险时，Redis 返回「已存在」但 DB 尚未提交（写后读延迟）该怎么处理？

# C2 库存扣减与防超卖

## 场景（业务里发生了什么）

秒杀场景：某 SKU 可用库存 10，50 个（或上万）并发请求各预扣 1 件；同时 Redis 可能抖动/宕机。

## 问题（为什么会坏）

- 「查库存 → 判断够不够 → 减库存」在并发下读到同一份旧值，全部通过校验 → 超卖（库存变负）；
- 只用 Redis 扣减：Redis 重启/丢数据会导致库存凭空恢复 → 超卖；
- 只用 DB 行锁：正确但热点行串行化，QPS 低。

## 方案对比

| 方案 | 正确性 | 性能 | 代价 |
| --- | --- | --- | --- |
| 纯 DB 条件更新 `WHERE available_stock >= ?` | 强（单行原子） | 热点行锁竞争 | 简单，正确性基线 |
| 纯 Redis 扣减 | 弱（宕机/丢数据即超卖） | 高 | 需要持久化与对账 |
| ✅ Redis Lua 预扣 + DB 条件更新 | 强（DB 最终事实） | 高（Redis 挡大部分并发） | 两套状态需要对账（M4） |
| 分布式锁 | 强 | 差（锁粒度粗、阻塞） | 不推荐做库存扣减 |

## 实现

- `inventory-service`：`ReserveStockCmdExe`
  1. `t_stock_reservation` 查 `(orderNo, skuId)`：`RESERVED/CONFIRMED` → 幂等返回；`RELEASED` → `B_RESERVATION_RELEASED`；
  2. 读 `t_stock`：不存在 → `B_STOCK_NOT_FOUND`；`Stock.hasEnough(qty)` 为假 → `B_STOCK_INSUFFICIENT`（DB 值先挡一层）；
  3. Redis Lua `stock_deduct.lua` 原子判断+扣减：`1` 成功 / `0` 不足 / `-1` 或 `null`（key 缺失）或**异常** → `NO_KEY`，降级为纯 DB；
  4. DB 条件更新 `available_stock = available_stock - qty WHERE sku_id=? AND available_stock >= qty`，影响 0 行 → 回补 Redis 并抛 `B_STOCK_INSUFFICIENT`；
  5. 插入 `t_stock_reservation`（`uk(order_no, sku_id)` 兜底并发重复预扣：冲突 → 回补 Redis → `B_IDEMPOTENT_CONFLICT`）；
  6. 多 SKU 时任一失败 → 已预扣项的 Redis 扣减逐个 `refund` 回补，DB 由事务回滚。
- 释放：`RESERVED → RELEASED`（CAS）成功才回补 DB 与 Redis，防并发重复回补。

## 验证

```bash
mvn -pl inventory-service -am test -Dtest=ReserveStockConcurrencyTest,ReserveStockCmdExeTest,RedisStockCacheGatewayImplTest
```

- `ReserveStockConcurrencyTest`（H2 真实 SQL + 事务，Redis 桩为 `NO_KEY` 即「Redis 不可用降级」）：库存 10、50 线程各预扣 1 → **成功恰 10、`B_STOCK_INSUFFICIENT` 恰 40、`available_stock = 0`、`t_stock_reservation(RESERVED) = 10`**。
- `RedisStockCacheGatewayImplTest.tryDeduct_redisDownDegradesToNoKey`：Redis 抛异常 → `NO_KEY`（不抛、不阻断主流程）。
- 单测：Redis `INSUFFICIENT` 不落 DB；`NO_KEY` 降级 DB 成功；DB 条件更新失败回补 Redis；多 SKU 部分失败补偿已扣项。

## 边界（不适用的场景、代价）

- Redis 不可用期间所有预扣落到 DB 行锁，QPS 退化到 DB 上限（正确性不降级）。
- Redis 与 DB 可能漂移（补偿失败、丢消息），M4 用对账任务发现并记录 `t_reconcile_diff`。
- 单行 DB 更新在极高并发下仍是瓶颈 → M4 分桶（C3）。

## 思考题

1. 为什么 `hasEnough` 前置判定不会引入「超卖」反而更安全？如果 Redis 与 DB 数值不一致时谁应该是权威？
2. 第 5 步插入预扣记录冲突时，为什么必须 `refund` Redis 而不只是回滚事务？

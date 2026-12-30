# C3 热点库存分桶与对账

## 场景（业务里发生了什么）

秒杀时上万个并发请求打向同一个 SKU：所有预扣都要更新 `t_stock` 的同一行，行锁把并发串行化。同时系统里有两套库存状态（DB + Redis），补偿失败、丢数据、人工改库都会让两者分叉，没人发现就会超卖或误拒。

## 问题（为什么会坏）

- 单行热点：`UPDATE t_stock SET available_stock = available_stock - ? WHERE sku_id=? AND available_stock >= ?` 正确，但同一行的排他锁让并发变成排队；
- 分桶后：总额度管理复杂（补货要分摊到桶、释放要回到原桶、查询要汇总）；
- 无对账：Redis 与 DB 的差异只能靠用户投诉发现；
- 反复对账产生重复告警：需要「同一业务键一条记录 + OPEN/RESOLVED 状态机」。

## 方案对比

| 方案 | 正确性 | 并发度 | 代价 |
| --- | --- | --- | --- |
| 单行条件更新（已实现） | 强 | 低（行锁串行） | 简单 |
| `SELECT ... FOR UPDATE` | 强 | 更低 | — |
| Redis 单 key 预扣 | 高 | Redis 单线程成瓶颈 | 持久化/对账问题 |
| ✅ 分桶（同 SKU 拆 N 行） | 强 | 高（N 倍行锁并行） | 桶内探测、按桶回补、对账 |
| 分桶 + Redis 按桶 key | 更高 | 更高 | 两套状态更复杂（本实现未做 Redis 分桶，Redis 仍按 SKU 聚合） |

**对账方案**：定时任务比对 DB（权威）与 Redis 缓存；差异写 `t_reconcile_diff`，恢复后自动置 `RESOLVED`；Redis 无 key 视为未预热，不报差异（避免全量误报）。

## 实现

**分桶（inventory-service）**

- 表：`t_stock.bucket_count`（0 = 单行模式，兼容存量数据）；`t_stock_bucket(sku_id, bucket_no, available_stock)`；`t_stock_reservation.bucket_no`。
- 预扣（`ReserveStockCmdExe`）：`stock.bucketed()` 时 `start = floorMod((orderNo + ":" + skuId).hashCode(), bucketCount)`，从 `start` 起顺序探测 `bucket_count` 个桶，`UPDATE t_stock_bucket SET available_stock = available_stock - ? WHERE sku_id=? AND bucket_no=? AND available_stock >= ?` 影响 1 行即命中，写入预扣记录 `bucket_no`；全部不足 → 回补 Redis + `B_STOCK_INSUFFICIENT`。
- 释放/退款回补（`ReleaseStockCmdExe` / `RestockStockCmdExe`）：`bucket_no != null` → `restore` 回原桶，否则回单行。
- 查询（`StockGatewayImpl.findById/findAll`）：分桶模式的可用库存 = 桶之和（单行 `available_stock` 仅作初始总量）。
- 种子数据：SKU 1001 开启 4 桶（4 × 25 = 100）。

**对账（inventory-service）**

- 表 `t_reconcile_diff(id, biz_type, biz_id, expected, actual, diff, status, created_at, updated_at)`，`uk(biz_type, biz_id)`。
- `ReconcileStockCmdExe`：遍历 `StockGateway.findAll()`；`StockCacheGateway.readAvailable(skuId)` 读 `stock:{sku}`（缺失/异常 → null → 跳过）；`expected != actual` → 新增/更新 `OPEN`（`diff = expected - actual`）；恢复一致且原为 `OPEN` → `RESOLVED`；已 `RESOLVED` 再次不一致 → 重新 `OPEN`。
- `StockReconcileJob`：`@Scheduled(fixedDelayString = "${inventory.reconcile-interval-ms:300000}")`。
- 查询接口：`GET /api/inventory/reconcile-diffs`。
- **人工制造差异（复现步骤）**：`redis-cli DECRBY stock:1001 5` → 等下一轮任务（或重启/手动触发）→ `GET /api/inventory/reconcile-diffs` 看到 `biz_id=1001, expected=<DB>, actual=<Redis>, diff=5, status=OPEN`；`redis-cli SET stock:1001 <DB值>` 后下一轮变为 `RESOLVED`。

## 验证

```bash
mvn -pl inventory-service -am test -Dtest=BucketOversellConcurrencyTest,ReserveStockConcurrencyTest,ReconcileStockCmdExeTest,ReconcileStockH2Test,RedisStockCacheGatewayImplTest
```

| 用例 | 结果 |
| --- | --- |
| **分桶并发不超卖**（H2，4 桶 3+3+2+2=10，50 线程各 1） | ✅ 成功恰 10、`SUM(available_stock)=0`、无负数、10 条预扣均带 `bucket_no`、每桶扣减 ≤ 初始量（`BucketOversellConcurrencyTest`） |
| 单行模式并发不超卖（回归） | ✅ 库存 10 / 50 线程 → 10 成功（`ReserveStockConcurrencyTest`） |
| 桶空探测下一桶并记录桶号 | ✅ `ReserveStockCmdExeTest.reserve_bucketProbing` |
| 全部桶不足 → `B_STOCK_INSUFFICIENT` | ✅ `reserve_bucketsExhausted` |
| 释放 / 退款回补回原桶 | ✅ `ReleaseStockCmdExeTest.release_restoresToOriginalBucket`、`RestockStockCmdExeTest.restock_restoresToOriginalBucket` |
| 对账：差异 → OPEN（expected/actual/diff 正确） | ✅ `ReconcileStockCmdExeTest.reconcile_mismatch_insertsOpenDiff` |
| 对账：重复对账只更新一条、不新增 | ✅ `reconcile_mismatch_updatesExistingOpen` |
| 对账：恢复 → RESOLVED；再次差异 → 重新 OPEN | ✅ `reconcile_recovered_marksResolved` / `reconcile_resolvedThenMismatch_reopens` / `ReconcileStockH2Test` |
| 对账：Redis 无 key → 跳过 | ✅ `reconcile_redisKeyMissing_skipped` |
| 分桶模式对账取桶之和（忽略过时单行值） | ✅ `ReconcileStockH2Test`（SKU2 桶和 12，单行 20） |
| `readAvailable`：数值 / 缺失 / 异常 | ✅ `RedisStockCacheGatewayImplTest.readAvailable` |

> 同一份 `mvn test` 全量：188 个测试全绿（common 9 · order 74 · inventory 60 · payment 45）。

## 边界（不适用的场景、代价）

- 分桶需要初始化（`bucket_count>0` 时必须有 `0..N-1` 连续的桶行，且桶之和 = 初始可用库存）；补货需按桶分摊（本实现未提供补货接口）。
- Redis 仍按 SKU 单 key 聚合，没有按桶拆分：Redis 单 key 仍是热点；对账的 `actual` 是该聚合值，所以 Redis 侧的扣减/回补必须精确（当前实现依赖 Lua 原子性）。
- 分桶模式不再维护 `t_stock.available_stock`，直接读该列的下游（报表/旧脚本）会看到过时值，文档已说明以桶之和为准。
- 对账是按 SKU 全量扫描（`findAll`），SKU 数很大时需要分页/增量；单轮对账在一个事务内，SKU 多时注意事务时长。
- 对账只发现差异、不自动修复（避免掩盖 bug）：修复动作应人工确认或后续加「按 DB 重刷 Redis」的显式接口。

## 思考题

1. 为什么起始桶要用 `(orderNo + ":" + skuId).hashCode()` 而不是 `skuId` 或随机数？（提示：同一订单重试的可预测性、热点分散。）
2. 如果某个桶的初始量为 0（大促后回收的桶），探测逻辑还能正确工作吗？
3. 对账任务发现差异后，应该自动以 DB 为准刷新 Redis 吗？什么情况下 DB 反而可能落后？

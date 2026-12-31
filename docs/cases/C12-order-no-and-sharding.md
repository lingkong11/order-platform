# C12 订单号、深分页、归档与分片（S16）

## 场景（业务里发生了什么）

订单表跑了两年，3000 万行：

- 用户翻到「我的订单」第 500 页，接口 8 秒才返回——`LIMIT 10000, 10` 把前 1 万行全扫出来再丢掉；
- 运营问「去年 3 月的订单还能查吗」，主表越来越大、备份越来越慢，但 99% 的订单早就是终态（已完成/已取消/已退款），再也不会变；
- 某天决定分 64 个库表，才发现订单号 `O1234567890123` 里没有任何分片信息——按单号查订单要广播 64 个分片。

## 问题（为什么会坏）

- **offset 分页**代价 = `O(offset + limit)`：页越深越慢；而且翻页期间有插入/删除会漏行或重复行（第 2 页的起点变了）；
- **热表无限增长**：终态订单和活跃订单混在一起，索引大、缓存命中低、DDL/备份慢；
- **没有分片键的查询**：`order_no` 是业务主键，但分片按 `user_id`——单号里不带分片位就得多一次映射或广播；
- **排序键不稳定**：只按 `created_at DESC` 排序时，同一毫秒的订单顺序不确定 → 翻页可能重复/漏行。

## 方案对比

| 问题 | 方案 | 结论 |
| --- | --- | --- |
| 深分页 | ① offset（`LIMIT offset, size`）② 游标 `(created_at, id) < (?, ?)` ③ 预计算页码→游标映射表 | ✅ ②：走 `(user_id, created_at, id)` 索引常数代价；① 保留兼容；③ 复杂度不值 |
| 排序稳定性 | 单列 `created_at` vs 复合 `(created_at, id)` | ✅ 复合：`id` 是 Snowflake，唯一且递增，做 tiebreaker |
| 游标形态 | 偏移量 / 可读时间字符串 / base64(epochMilli:id) | ✅ base64url 不透明串：客户端不能改、无时区歧义 |
| 热数据膨胀 | ① 直接删 ② 归档表 + 定时搬 ③ 时间分区表（DROP PARTITION） | ✅ ②：可追溯 + 实现简单；③ 留作扩展（唯一索引必须含分区键，改造大） |
| 归档一致性 | 先删后写 / 先写后删 / 同一事务 insert-select + delete | ✅ 同事务单批原子，失败整批回滚 |
| 分片键 | `user_id` / `order_no` / 时间 | ✅ `user_id` + 单号内嵌分片位 |
| 单号格式 | 纯雪花 `O<id>` / `O<分片2位>-<雪花>` | ✅ 后者：点查零广播；旧单号解析失败降级广播 |

## 实现

### 1. 游标分页（`GET /api/orders/cursor?userId=&cursor=&size=`）

- SQL：`WHERE user_id = ? AND (created_at < ? OR (created_at = ? AND id < ?)) ORDER BY created_at DESC, id DESC LIMIT ?`（`OrderGatewayImpl.listByUserAfter`）
- 索引：`idx_user_created (user_id, created_at DESC, id DESC)`（原索引缺 `id`）
- 游标：`base64url("{createdAtEpochMilli}:{id}")`（无填充）；解析失败 → `B_BAD_REQUEST`
- 返回：`{items, nextCursor, hasMore}`；实现取 `size + 1` 条判 `hasMore`，`size` 上限 100
- 代码：`ListOrdersCursorQryExe`（app）→ `OrderGateway.listByUserAfter`（domain）→ `OrderGatewayImpl`（infra）

### 2. 归档（`t_order_archive` + `t_order_item_archive`）

- 条件：`status IN ('COMPLETED','CANCELLED','REFUNDED') AND updated_at < now - retention-days(90)`
- 搬运：`OrderArchiveGatewayImpl.archiveBatch`（`@Transactional`）：`INSERT INTO t_order_archive SELECT ... WHERE order_no IN (...)` → 明细同构 → `DELETE` 主表；`order_no` 唯一索引兜底防重
- 调度：`OrderArchiveJob` 每 `order.archive.interval-ms`（默认 1h）；每批 `batch-size`（500）；一轮最多 `max-batches-per-run`（20）批
- 终态定义来自状态机：`COMPLETED` / `CANCELLED` / `REFUNDED` 不允许再迁移 → 归档不会与状态变更竞争

### 3. 分片路由（最小实现）

- `domain/order/ShardRouter`：`shardOfUser`（`floorMod(userId, 64)`）、`newOrderNo`（`O<两位分片>-<雪花ID>`）、`shardOfOrderNo`（新格式解析，旧格式返回 null）、`route`
- `CreateOrderCmdExe` 改用 `ShardRouter.newOrderNo(userId)`；其余业务只把订单号当不透明字符串
- 设计文档 `docs/sharding.md`（分片键选型、路由矩阵、ShardingSphere 对比、迁移路径）

## 验证

```bash
mvn -pl order-service -am test -Dtest=ShardRouterTest,ListOrdersCursorQryExeTest,DeepPaginationTest,ArchiveOrdersCmdExeTest -Dsurefire.failIfNoSpecifiedTests=false
```

**游标分页 vs offset（H2 3000 行、每页 20 条、翻完 150 页）**：

```
run 1: [DEEP-PAGE] rows=3000 page=20 | offset: total=945ms deepPage(offset=2980)=3ms | cursor: total=1816ms deepPage=16ms
run 2: [DEEP-PAGE] rows=3000 page=20 | offset: total=891ms deepPage(offset=2980)=2ms | cursor: total=1716ms deepPage=3ms
```

如实解读（不夸大）：

- ✅ **正确性**：两种分页取出的 150 页订单号序列**完全一致**（不重不漏），断言 `offsetOrderNos == cursorOrderNos`；
- ⚠️ **在 H2 上游标反而更慢**（两次运行 total 891–945ms vs 1716–1816ms，深页 2–3ms vs 3–16ms）：H2 是内存库，`OFFSET 2980` 几乎零成本（扫描 3000 行内存行），而游标每页多一次 MyBatis 查询 + 游标编解码 + 明细装载。**这组数字不能证明游标更快**——它只证明语义正确；
- 游标的价值在 MySQL 大数据量：`OFFSET 100000` 需要回表扫描 100010 行再丢弃，而 seek 用 `(user_id, created_at, id)` 索引定位后只取 10 行（可在 MySQL 上 `EXPLAIN` 验证：offset 的 `rows` 随页码线性增长，seek 的 `rows` 恒定）。本机无 Docker/MySQL，**这条未实测**，验证方法写在 `docs/perf.md §2`。

| 用例 | 结果 |
| --- | --- |
| 3000 行、150 页：offset 与游标序列完全一致、无重复 | ✅ `DeepPaginationTest.offsetAndCursorReturnSameSequence` |
| 非法游标 → `B_BAD_REQUEST`，不查库 | ✅ `ListOrdersCursorQryExeTest.invalidCursorRejected` |
| `hasMore` 判定与 `nextCursor` 指向本页最后一条 `(created_at,id)` | ✅ `hasMoreAndNextCursor` / `lastPageHasNoCursor` |
| 游标解析回 `(created_at, id)` 作为查询条件 | ✅ `cursorDecodedToCondition` |
| `size=1000` 被截断为 100（查询多取 1 条） | ✅ `sizeCapped` |
| 归档只搬超期终态订单、明细一起搬、非终态/未到期留下 | ✅ `ArchiveOrdersCmdExeTest.archivesOnlyOldTerminalOrders`（3 单搬走：COMPLETED/CANCELLED/REFUNDED；保留 COMPLETED-10天、PAID-100天、PENDING-100天） |
| 重复执行归档幂等（第二次搬 0 单） | ✅ `repeatedRunIsIdempotent` |
| 批大小与每轮批数上限 | ✅ `respectsBatchAndMaxBatches` |
| 同事务：归档写入唯一键冲突 → 整批回滚，主表订单与明细不丢 | ✅ `rollbackWhenArchiveInsertFails` |
| 同一用户同分片 / 64 分片全覆盖 / 单号解析回分片 / 旧格式返回 null / 无信息抛异常 | ✅ `ShardRouterTest`（5 例） |

## 边界（不适用的场景、代价）

- 游标分页**不能跳页**（不能「直接去第 100 页」），只能上一页/下一页；产品要跳页就得加「页码 → 游标」映射或接受 offset 的代价。
- 游标分页在翻页期间**新增的订单**不会出现在已经翻过的页里（seek 语义：以锚点为界）；`(created_at, id)` 相同行的顺序由 `id` 保证唯一。
- 归档只搬 `t_order` / `t_order_item`；`t_order_status_log`、`t_refund`、`t_outbox` 没有一起归档（需要按 `order_no` 关联搬，属于扩展）；归档后 `GET /api/orders/{orderNo}` 查不到（**没有做冷热合并查询**）。
- 归档按 `updated_at` 判断，依赖每次状态变更都更新 `updated_at`；若历史数据 `updated_at` 不准确，可能搬早/搬晚（本项目的写入路径都会更新）。
- `ShardRouter` 只是**路由计算**：没有真实 64 分片的数据源、没有跨分片归并、没有分布式事务；真正上 ShardingSphere 时 `(created_at, id) < (?, ?)` 元组比较需要确认其 SQL 支持（ShardingSphere 对 OR 展开的元组路由支持有限，可能需要改写成 `created_at <= ?` 范围 + 内存过滤，或把 `id` 作为单调游标只按 `id` 分页）。
- 分片位暴露分片数（`O07`）且 `shard` 由 `userId` 决定 → 知道 `userId` 的人能算出分片；这不是安全问题（分片不是安全边界），但要避免在文档/接口里暴露拓扑。
- 若将来改分片数（64 → 256），单号里 2 位分片号不够 → 要么一次性迁移，要么单号内嵌 3 位 + 解析兼容旧格式（`ShardRouter.shardOfOrderNo` 需要返回分片数与分片号）。

## 思考题

1. 为什么游标要用 `(created_at, id)` 两个字段，而不是只用 `created_at` 或只用 `id`？
2. 归档条件用 `updated_at` 还是 `created_at`？如果一笔订单 2 年前创建、昨天才退款（`updated_at` 是昨天），应该什么时候归档？
3. 归档表为什么保留 `order_no` 唯一索引？只保留主键行不行？
4. 分片后「超时未支付扫描」为什么是广播查询？64 分片下怎么减少扫的片数？（提示：按 `expire_at` 分片 / 每片本地任务 / 归档）
5. 如果游标分页接口要改成「按 `id` 单列倒序」——Snowflake ID 单调递增，能不能省掉 `created_at`？会丢失什么？
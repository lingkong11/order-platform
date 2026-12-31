# Design

## 1. 游标分页（seek）

| 方案 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- |
| offset 分页（现状 `Page`） | 实现简单、可跳页 | 深页要扫描并丢弃 `offset` 行，越翻越慢；并发插入/删除会漏行或重复 | 保留兼容，不作为深翻方案 |
| 游标分页 `(created_at, id) < (?, ?)` | 走索引定位，常数代价；翻页稳定（以最后一行为锚点） | 不能跳页；需要稳定的排序键（`created_at` 可能相同 → 加 `id` 作 tiebreaker） | ✅ 新增 `/api/orders/cursor` |
| 预计算「页码 → 游标」映射（ES / 聚合表） | 保留跳页体验 | 维护成本高 | 留作扩展 |

- 排序键 `ORDER BY created_at DESC, id DESC`；条件 `created_at < ? OR (created_at = ? AND id < ?)`（写法对 MySQL/H2 都友好）。
- 索引：`idx_user_created (user_id, created_at DESC, id DESC)`（原索引缺 `id`，range 定位后还要回表过滤）。
- 游标编码：`base64url(createdAtEpochMilli + ":" + id)`。**不用偏移量**，不用可读的 `created_at` 字符串（避免时区/格式歧义）。解析失败 → `B_BAD_REQUEST`。
- 取 `size + 1` 条判断 `hasMore`；`nextCursor` 用第 `size` 条的 `(created_at, id)`；只返回 `size` 条。

## 2. 归档

| 方案 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- |
| 直接删除历史订单 | 表小 | 不可追溯、审计/对账缺数据 | 不采用 |
| 分区表（按时间分区，DROP PARTITION） | 清理最快 | 需要 MySQL 分区表设计，跨分区查询与唯一索引受限（唯一索引必须包含分区键） | 留作扩展（`docs/sharding.md` 讨论） |
| 归档表 + 定时任务搬冷数据 | 热表瘦身、冷数据仍可查、实现简单 | 需要归档任务与容量规划 | ✅ 采用 |
| 归档到对象存储（只留索引） | 最省钱 | 查询需反查、实现成本高 | 不采用 |

- 归档条件：`status IN ('COMPLETED','CANCELLED','REFUNDED')`（终态，状态机不会再变）且 `updated_at < cutoff`。
- 单批：`SELECT ... LIMIT batch-size` → `INSERT INTO t_order_archive SELECT ... WHERE order_no IN (...)` → 明细同构写入 `t_order_item_archive` → `DELETE` 主表明细与主表（同一个本地事务，批内原子；失败回滚该批）。
- 幂等：以 `order_no` 为键，主表已删除的行不会再次被选中；归档表 `order_no` 上加唯一索引，重复插入会在事务内失败回滚（保底）。
- 任务每 `interval-ms`（默认 1h）执行一次，每轮最多 `max-batches-per-run`（默认 20）批，防止一次跑太久锁表。
- 归档后查询：`GET /api/orders/{orderNo}` 仍只查热表（本项目不做冷热合并查询，文档说明边界）。

## 3. 分片路由（最小实现 + 设计文档）

- 分片键 `user_id`，`shard = floorMod(userId, 64)`；同一用户所有订单落同一分片，列表查询 `WHERE user_id=?` 天然单分片。
- 订单号内嵌分片位：`O<两位分片号>-<雪花ID>`（例：`O07-1234567890123`）。`shardOfOrderNo` 解析 1..2 位；解析不出（旧格式 `O123...`）返回 `null`，调用方降级为「按用户路由」或「广播」。
- 实现放 `domain/order/ShardRouter`（纯函数、无框架依赖，便于单测）；真正的分库路由（ShardingSphere-JDBC / 自研 `DataSource` 路由）只在文档中给方案对比，不在本项目引入中间件。
- 跨分片扫描（`status + expire_at` 超时扫描）策略：每分片并行查询 + 汇总（文档给出；本项目单库实现不拆）。

## 4. 对一致性 / 幂等 / 并发的影响

- 游标分页只读，不影响写路径；`(created_at, id)` 稳定排序，但并发插入仍可能让「新订单出现在已翻过的页之外」——这是 seek 分页的固有语义（无重复、可能漏掉翻页期间新增的记录），文档说明。
- 归档搬走终态订单，状态机不会再改它们；超时扫描只查 `PENDING_PAYMENT`，不会与归档条件重叠。退款/回调的 `UPDATE ... WHERE status IN (...)` 对已归档订单影响 0 行 → 记录日志，不重试。
- 订单号格式变了：`HandleOrderTimeout`、支付回调等都用订单号做字符串匹配/路由，不解析内部结构（`ShardRouter` 之外无解析）；旧数据仍能按 `order_no` 唯一键查到。

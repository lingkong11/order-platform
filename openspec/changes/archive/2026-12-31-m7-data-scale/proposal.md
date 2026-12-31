# Proposal

## Why

订单表会随时间无限增长：offset 分页在深页要扫描并丢弃前 N 行（`LIMIT 100000, 10`），列表接口越翻越慢；历史订单与热数据挤在一张表里，索引变大、归档与清理无从下手；单库容量有上限，按 `user_id` 分片的规则也还没有落到代码。

M7 补齐「数据规模」三件事：**游标分页（seek）**替代深 offset、**归档表 + 归档任务**把终态老订单搬到冷表、**分片路由**的设计文档与最小实现（订单号内嵌分片位）。

## What Changes

- **游标分页**：`GET /api/orders/cursor?userId=&cursor=&size=`，按 `(created_at, id)` 倒序 seek；返回 `{items, nextCursor, hasMore}`；游标是上一页最后一行的 `(created_at, id)` 的 base64 编码；非法游标 → 400；`size` 上限 100。索引从 `idx_user_created (user_id, created_at DESC)` 扩为 `(user_id, created_at DESC, id DESC)`。
- **归档**：新增 `t_order_archive`、`t_order_item_archive`；`OrderArchiveJob` 定时把「终态（COMPLETED / CANCELLED / REFUNDED）且 `updated_at` 早于 `now - order.archive.retention-days`（默认 90 天）」的订单按批（`order.archive.batch-size` 默认 500）搬到归档表，同一事务内 insert-select + delete。
- **分片路由**：`docs/sharding.md` 设计文档（64 库表按 `user_id` 分片、订单号内嵌 2 位分片位、跨分片查询策略、迁移路径）；`ShardRouter` 最小实现（`shardOfUser` / `newOrderNo` / `shardOfOrderNo`）并让下单生成的订单号携带分片位（格式 `O<两位分片>-<雪花ID>`）。

## Capabilities

### New Capabilities

- `order/order-archive`：终态订单归档

### Modified Capabilities

- `order/order-lifecycle`：新增游标分页接口（offset 分页保留）

## Impact

- 表结构：新增 `t_order_archive`、`t_order_item_archive`；`t_order` 索引 `idx_user_created` 增加 `id` 列
- 接口：新增 `GET /api/orders/cursor`；订单号格式变更（`O<shard>-<id>`，旧订单号仍可查询，只是无法从单号解析分片）
- 配置：`order.archive.retention-days`、`order.archive.batch-size`、`order.archive.interval-ms`、`order.archive.max-batches-per-run`

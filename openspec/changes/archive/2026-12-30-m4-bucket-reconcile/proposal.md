# Proposal

## Why

热点 SKU 的库存是一行数据库记录：所有预扣都打在同一个 `t_stock` 行上，行锁把并发串行化；同时 Redis 与 DB 两套库存状态没有对账手段，补偿失败/丢数据只能靠人工发现。

## What Changes

- **热点库存分桶**：`t_stock.bucket_count`（0 = 单行模式，兼容现有数据）+ `t_stock_bucket(sku_id, bucket_no, available_stock)`；`bucket_count > 0` 时预扣按 `hash(orderNo) % N` 选桶，桶内条件更新，桶空按序探测其余桶；`t_stock_reservation.bucket_no` 记录命中的桶，释放/回补回原桶；查询/对账的可用库存 = 桶之和
- **库存对账任务**：`ReconcileStockCmdExe` 比对 DB 权威库存（桶之和或单行）与 Redis `stock:{sku}`，不一致写入 `t_reconcile_diff`（`uk(biz_type, biz_id)` 单条记录，OPEN / RESOLVED 状态迁移）；定时任务 `StockReconcileJob`（默认每 5 分钟）；`GET /api/inventory/reconcile-diffs` 查询差异
- 文档：`docs/cases/C3-hot-stock-bucket.md`（含人工制造差异的操作步骤）

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `inventory/stock-reservation`：新增「热点库存分桶」「库存对账」

## Impact

- 表：新增 `t_stock_bucket`、`t_reconcile_diff`；`t_stock` 加 `bucket_count`；`t_stock_reservation` 加 `bucket_no`
- 配置：`inventory.reconcile-interval-ms`（默认 300000）
- 种子数据：SKU 1001 开启 4 桶（4 × 25）

# Tasks

## 1. 分桶

- [x] 1.1 domain：`Stock.bucketCount`、`StockReservation.bucketNo`、`StockBucketGateway`
- [x] 1.2 infra：`t_stock_bucket` DO/Mapper/GatewayImpl；`StockGatewayImpl.findById/findAll` 桶感知；`StockReservationGatewayImpl` 持久化 `bucket_no`
- [x] 1.3 app：`ReserveStockCmdExe` 选桶/探测/记录桶号；`ReleaseStockCmdExe`/`RestockStockCmdExe` 回原桶
- [x] 1.4 测试：分桶并发不超卖（H2）、桶满探测、释放回原桶、单行模式不受影响

## 2. 对账

- [x] 2.1 `t_reconcile_diff` DDL + `ReconcileDiff`/`ReconcileStatus`/`ReconcileGateway`
- [x] 2.2 `StockCacheGateway.readAvailable` + Redis 实现（key 缺失/异常返回 null）
- [x] 2.3 `ReconcileStockCmdExe`（OPEN/RESOLVED 状态迁移）+ `StockReconcileJob` + `GET /api/inventory/reconcile-diffs`
- [x] 2.4 测试：差异写入、重复对账更新、恢复置 RESOLVED、Redis 无 key 跳过、H2 端到端

## 3. 收尾

- [x] 3.1 `docker/mysql/init.sql`（新表 + 种子 4 桶）+ H2 schema
- [x] 3.2 文档 `docs/cases/C3-hot-stock-bucket.md` + DESIGN/README/architecture
- [x] 3.3 delta 合并、归档、全套测试绿


---

**完成记录（2026-12-30）**：分桶（`t_stock.bucket_count` + `t_stock_bucket` + 预留 `bucket_no`，选桶/探测/回原桶，H2 并发 4 桶 10 库存 50 线程恰 10 成功）；对账（`t_reconcile_diff` + `ReconcileStockCmdExe` OPEN/RESOLVED + `StockReconcileJob` 5 分钟 + `GET /api/inventory/reconcile-diffs`）。全套 188 测试绿（common 9 · order 74 · inventory 60 · payment 45）。文档 `docs/cases/C3-hot-stock-bucket.md`。

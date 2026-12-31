# Tasks

## 1. 游标分页

- [x] 1.1 `OrderGateway.listByUserAfter(userId, createdAt, id, size)` + `OrderGatewayImpl` 实现（items 批量装载复用）
- [x] 1.2 `ListOrdersCursorQry` / `OrderCursorPage` / `ListOrdersCursorQryExe`（游标编解码、size 上限、hasMore）；`OrderServiceI` + `OrderController` `GET /api/orders/cursor`
- [x] 1.3 索引：`init.sql` 的 `idx_user_created` 增加 `id`；H2 schema 补索引
- [x] 1.4 测试：`ListOrdersCursorQryExeTest`（非法游标 / hasMore / size 上限）、`DeepPaginationTest`（H2 3000 行 offset vs cursor 对比，输出耗时）

## 2. 归档

- [x] 2.1 DDL：`t_order_archive`、`t_order_item_archive`（`init.sql` + H2 schema）
- [x] 2.2 `OrderArchiveGateway`（domain）+ `OrderArchiveMapper` / `OrderArchiveGatewayImpl`（insert-select + delete，同事务）
- [x] 2.3 `ArchiveOrdersCmdExe` + `OrderArchiveJob`（配置 `order.archive.*`）；`@EnableScheduling` 已有
- [x] 2.4 测试：`ArchiveOrdersCmdExeTest`（H2：只归档终态且超期的订单；未到期/非终态不搬；明细一起搬；重复执行不重复搬）

## 3. 分片路由与文档

- [x] 3.1 `ShardRouter`（`shardOfUser` / `newOrderNo` / `shardOfOrderNo` / `route`），`CreateOrderCmdExe` 改用 `ShardRouter.newOrderNo(userId)`
- [x] 3.2 测试：`ShardRouterTest`（同用户同分片 / 分布均匀 / 单号解析回分片 / 旧格式返回 null）
- [x] 3.3 文档：`docs/sharding.md`、`docs/cases/C12-order-no-and-sharding.md`、`docs/perf.md` 深分页实测、DESIGN/README/architecture/project.md

## 4. 收尾

- [x] 4.1 全套测试绿，统计测试数
- [x] 4.2 spec delta 合入 `openspec/specs/`（`order-lifecycle` 游标分页、`order-archive` 新 capability），归档 change，提交推送
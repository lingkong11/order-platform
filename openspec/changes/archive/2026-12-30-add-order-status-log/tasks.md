# Tasks

## 1. 数据层

- [x] 1.1 `docker/mysql/init.sql` 新增 `t_order_status_log` 表（见 design.md D1），本地 H2 测试用同样 DDL
- [x] 1.2 `infrastructure/persistence`：`OrderStatusLogDO` + `OrderStatusLogMapper`
- [x] 1.3 `domain/order`：`StatusChangeReason` 枚举（CREATE / PAYMENT / USER_CANCEL / TIMEOUT）

## 2. 写入

- [x] 2.1 `OrderGateway.updateStatus(orderNo, from, to, reason)`：CAS 成功后同事务写一条流水
- [x] 2.2 接入 4 个调用点：`CreateOrderCmdExe`（CREATE）、`CancelOrderCmdExe`（USER_CANCEL）、`HandleOrderTimeoutCmdExe`（TIMEOUT）、`HandleOrderPaidCmdExe`（PAYMENT）
- [x] 2.3 单测：CAS 失败不写流水；同一状态重复迁移（幂等命中）不重复写

## 3. 查询接口

- [x] 3.1 `OrderStatusLogDTO` + `GetOrderStatusLogQryExe`（订单不存在抛 `B_ORDER_NOT_FOUND`，存在则正序返回）
- [x] 3.2 `adapter/controller/OrderController` 新增 `GET /api/orders/{orderNo}/status-logs`
- [x] 3.3 接口测试：正常查询（按时间正序）、订单不存在

## 4. 收尾

- [x] 4.1 `mvn -q test` 全绿，更新 `docs/architecture.md` 数据模型小节
- [x] 4.2 归档 change 到 `openspec/changes/archive/YYYY-MM-DD-add-order-status-log/`（归档时 delta 会合入 `openspec/specs/order/order-lifecycle/spec.md`）


---

**完成记录（2026-12-30）**：`t_order_status_log` 已建表（`docker/mysql/init.sql`）；`OrderGatewayImpl.updateStatus` 在 CAS 成功后同事务追加流水（reason: CREATE / USER_CANCEL / TIMEOUT / PAYMENT）；新增 `GET /api/orders/{orderNo}/status-logs`（`GetOrderStatusLogQryExe`）。`mvn test` 全绿（87 个用例，含 6 条 ArchUnit 规则）。delta 已合入 `openspec/specs/order/order-lifecycle/spec.md`。

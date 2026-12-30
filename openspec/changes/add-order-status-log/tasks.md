# Tasks

## 1. 数据层

- [ ] 1.1 `docker/mysql/init.sql` 新增 `t_order_status_log` 表（见 design.md D1），本地 H2 测试用同样 DDL
- [ ] 1.2 `infrastructure/persistence`：`OrderStatusLogDO` + `OrderStatusLogMapper`
- [ ] 1.3 `domain/order`：`StatusChangeReason` 枚举（CREATE / PAYMENT / USER_CANCEL / TIMEOUT）

## 2. 写入

- [ ] 2.1 `OrderGateway.updateStatus(orderNo, from, to, reason)`：CAS 成功后同事务写一条流水
- [ ] 2.2 接入 4 个调用点：`CreateOrderCmdExe`（CREATE）、`CancelOrderCmdExe`（USER_CANCEL）、`HandleOrderTimeoutCmdExe`（TIMEOUT）、`HandleOrderPaidCmdExe`（PAYMENT）
- [ ] 2.3 单测：CAS 失败不写流水；同一状态重复迁移（幂等命中）不重复写

## 3. 查询接口

- [ ] 3.1 `OrderStatusLogDTO` + `GetOrderStatusLogQryExe`（订单不存在抛 `B_ORDER_NOT_FOUND`，存在则正序返回）
- [ ] 3.2 `adapter/controller/OrderController` 新增 `GET /api/orders/{orderNo}/status-logs`
- [ ] 3.3 接口测试：正常查询（按时间正序）、订单不存在

## 4. 收尾

- [ ] 4.1 `mvn -q test` 全绿，更新 `docs/architecture.md` 数据模型小节
- [ ] 4.2 归档 change 到 `openspec/changes/archive/YYYY-MM-DD-add-order-status-log/`（归档时 delta 会合入 `openspec/specs/order/order-lifecycle/spec.md`）

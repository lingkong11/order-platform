# Proposal

## Why

订单状态目前只保存在 `t_order.status` 的「当前值」里：无法回答「这笔单什么时候从待支付变成已支付、是谁/什么原因取消的」，排查问题只能翻日志；也不满足学习蓝图里 S10「状态机与业务流水」的审计诉求（任何状态驱动的系统都需要可追溯的历史）。

## What Changes

- 新增 `t_order_status_log` 表：订单号、变更前状态、变更后状态、原因、发生时间
- 每次成功状态迁移（创建、支付成功、用户取消、超时关单）在**同一事务**内写一条流水；失败迁移不写
- 新增查询接口 `GET /api/orders/{orderNo}/status-logs`，按时间正序返回

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `order/order-lifecycle`：新增两条需求 ——「状态变更流水」、「查询订单状态流水」

## Impact

- 代码：`order-service`（新建 change 的 Executor 写流水、QryExe 查询、Controller 接口）、`common`（DTO）
- 数据库：新增表 `t_order_status_log`（`docker/mysql/init.sql` 同步）
- API：新增 `GET /api/orders/{orderNo}/status-logs`
- 依赖：无新依赖

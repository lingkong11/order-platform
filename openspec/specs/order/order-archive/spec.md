# 订单归档 Specification

## Purpose

把终态且超过保留期的订单从热表搬到归档表：热表瘦身、归档数据可追溯、搬运过程原子且幂等。

## Requirements

### Requirement: 终态订单归档

系统 SHALL 提供订单归档能力：仅当订单状态为终态（`COMPLETED`、`CANCELLED`、`REFUNDED`）且最后更新时间早于「当前时间 − 保留天数」时，才把订单及其明细移入归档表；归档 SHALL 在同一事务内完成「写入归档表 + 从主表删除」；未到保留期或非终态的订单 SHALL 留在主表；重复执行归档 SHALL 不产生重复归档记录。

#### Scenario: 超期的终态订单被归档

- GIVEN 订单 O1 状态 `COMPLETED`，`updated_at` 早于 90 天前
- WHEN 执行归档任务
- THEN `t_order` 中不存在 O1
- AND `t_order_archive` 中存在 O1，明细在 `t_order_item_archive` 中

#### Scenario: 未到保留期的终态订单不归档

- GIVEN 订单 O2 状态 `COMPLETED`，`updated_at` 在 10 天前
- WHEN 执行归档任务
- THEN O2 仍在 `t_order`

#### Scenario: 非终态订单不归档

- GIVEN 订单 O3 状态 `PAID`，`updated_at` 早于 90 天前
- WHEN 执行归档任务
- THEN O3 仍在 `t_order`

#### Scenario: 重复执行归档任务

- GIVEN 归档任务已执行过一次
- WHEN 再次执行
- THEN 已归档的订单不会再产生一条归档记录，主表也不受影响

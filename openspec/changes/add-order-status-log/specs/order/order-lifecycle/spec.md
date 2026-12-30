# Spec Delta

## ADDED Requirements

### Requirement: 状态变更流水

系统 SHALL 在订单每次状态迁移成功时记录一条状态流水，包含订单号、变更前状态、变更后状态、迁移原因与发生时间；流水与状态变更在同一事务中写入，迁移失败时不产生流水。

#### Scenario: 支付成功记录流水

- GIVEN 订单处于 `PENDING_PAYMENT`
- WHEN 支付成功事件处理完成
- THEN 新增一条流水：from=`PENDING_PAYMENT`、to=`PAID`、原因=`PAYMENT`

#### Scenario: 超时关单记录流水

- GIVEN 订单处于 `PENDING_PAYMENT` 且已过支付截止时间
- WHEN 超时处理完成
- THEN 新增一条流水：from=`PENDING_PAYMENT`、to=`CANCELLED`、原因=`TIMEOUT`

#### Scenario: 用户取消记录流水

- GIVEN 订单处于 `PENDING_PAYMENT`
- WHEN 用户取消成功
- THEN 新增一条流水：from=`PENDING_PAYMENT`、to=`CANCELLED`、原因=`USER_CANCEL`

#### Scenario: 迁移失败不写流水

- GIVEN 订单已处于 `PAID`
- WHEN 用户取消请求被拒绝
- THEN 不产生新的状态流水

### Requirement: 查询订单状态流水

系统 SHALL 提供按订单号查询状态流水的接口，按发生时间正序返回该订单的全部流水。

#### Scenario: 查询流水

- GIVEN 订单 O 依次经历了创建、支付成功
- WHEN 调用 `GET /api/orders/{orderNo}/status-logs`
- THEN 按时间正序返回对应的流水记录

#### Scenario: 查询不存在的订单的流水

- GIVEN 订单号不存在
- WHEN 调用 `GET /api/orders/{orderNo}/status-logs`
- THEN 返回「订单不存在」业务错误

## ADDED Requirements

### Requirement: 已支付订单退款

系统 SHALL 在收到退款成功事件后累计订单已退金额；当累计退款达到应付金额时，订单状态 SHALL 由 `PAID` 迁移为 `REFUNDED` 并回补库存；部分退款时订单保持 `PAID`。

#### Scenario: 全额退款

- GIVEN 订单 O 状态为 PAID，应付 1000 分，已退 0
- WHEN 收到退款事件 amount=1000
- THEN 订单状态为 REFUNDED，`refunded_amount=1000`
- AND 写入一条状态流水（reason=REFUND）
- AND 调用库存 `restock`

#### Scenario: 部分退款

- GIVEN 订单 O 状态为 PAID，应付 1000 分
- WHEN 收到退款事件 amount=300
- THEN 订单保持 PAID，`refunded_amount=300`
- AND 不调用库存 `restock`

#### Scenario: 退款事件重复投递

- GIVEN 同一退款事件已处理
- WHEN 再次投递
- THEN `refunded_amount` 不重复累加，状态不变

#### Scenario: 对已取消订单退款事件

- GIVEN 订单状态为 CANCELLED
- WHEN 收到退款事件
- THEN 不改变订单状态，记录错误日志并确认消费

## ADDED Requirements

### Requirement: 支付回调验签与金额校验

系统 SHALL 在受理支付回调前校验收款签名与时间窗，并校验回调金额与支付单金额一致；任一不满足 SHALL 拒绝本次回调且不改变支付单状态。

#### Scenario: 签名错误

- GIVEN 支付单 P 处于 INIT
- WHEN 回调携带错误的 `sign`
- THEN 返回 `B_SIGNATURE_INVALID`
- AND 支付单状态仍为 INIT，不产生 `ORDER_PAID` 事件

#### Scenario: 回调过期（重放）

- GIVEN `timestamp` 与当前时间相差超过 300 秒
- WHEN 回调到达
- THEN 返回 `B_CALLBACK_EXPIRED`
- AND 支付单状态不变

#### Scenario: 回调金额与支付单不一致

- GIVEN 支付单 P 金额为 1000 分
- WHEN 签名合法但回调 `amount=1`
- THEN 返回 `B_PAYMENT_AMOUNT_MISMATCH`
- AND 支付单状态不变

#### Scenario: 订单消费支付事件时金额不符

- GIVEN 订单应付 1199800 分，`ORDER_PAID` 事件携带金额 1 分
- WHEN order-service 消费该事件
- THEN 订单保持 PENDING_PAYMENT（不置为 PAID）
- AND 记录错误日志并确认消费（不无限重试）

### Requirement: 退款（全额 / 部分）

系统 SHALL 支持对已成功支付的支付单发起全额或部分退款；累计退款金额 SHALL 不超过实付金额；同一幂等键的重复退款请求 SHALL 只创建一笔退款单。

#### Scenario: 全额退款

- GIVEN 支付单 P 已 SUCCESS，实付 1000 分，无退款
- WHEN 调用 `POST /api/payments/{payNo}/refunds` 退款 1000 分
- THEN 退款单状态 SUCCESS
- AND 发布 `ORDER_REFUNDED` 事件（amount=1000）
- AND 支付单 `refunded_amount=1000`

#### Scenario: 部分退款累计

- GIVEN 支付单 P 实付 1000 分，已退 300 分
- WHEN 再退 200 分
- THEN 退款成功，`refunded_amount=500`

#### Scenario: 超过可退金额

- GIVEN 支付单 P 实付 1000 分，已退 800 分
- WHEN 再退 300 分
- THEN 返回 `B_REFUND_AMOUNT_EXCEEDED`
- AND 不创建退款单、不发布事件

#### Scenario: 幂等键重复

- GIVEN 已用幂等键 K 为支付单 P 创建退款单 R
- WHEN 再次携带同一个 K 调用退款
- THEN 返回同一退款单 R
- AND 不重复累加 `refunded_amount`

#### Scenario: 未支付的支付单不能退款

- GIVEN 支付单状态为 INIT 或 FAILED
- WHEN 发起退款
- THEN 返回 `B_PAYMENT_STATUS_INVALID`

#### Scenario: 并发退款不超退

- GIVEN 支付单实付 1000 分
- WHEN 20 个不同幂等键的退款请求各退 100 分并发到达
- THEN 恰好 10 个成功，`refunded_amount=1000`，其余返回 `B_REFUND_AMOUNT_EXCEEDED`

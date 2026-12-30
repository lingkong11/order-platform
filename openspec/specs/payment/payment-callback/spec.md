# 支付与回调 Specification

## Purpose

支付单的创建与支付渠道回调（mock 渠道）：回调幂等、失败不改支付状态、支付成功后通过事件驱动订单变更为已支付。

## Requirements

### Requirement: 创建支付单

系统 SHALL 为指定订单创建状态为 `INIT` 的支付单并返回支付单号；请求缺少订单号或金额为负时拒绝。

#### Scenario: 创建支付单

- GIVEN 订单号 O 与金额 A（分）
- WHEN 调用 `POST /api/payments`
- THEN 返回状态为 `INIT` 的支付单号，金额等于 A

#### Scenario: 请求参数非法

- GIVEN 请求缺少 orderNo 或 amount < 0
- WHEN 调用 `POST /api/payments`
- THEN 返回参数错误（400），且不创建支付单

### Requirement: 支付回调只生效一次

支付渠道对同一支付单的回调 SHALL 只生效一次：首次回调把支付单从 `INIT` 推进到 `SUCCESS` 或 `FAILED`；对已非 `INIT` 的支付单再次回调直接返回当前状态，不重复发布事件。

#### Scenario: 成功回调

- GIVEN 支付单处于 `INIT`
- WHEN 渠道回调 `success=true`
- THEN 支付单状态变为 `SUCCESS`
- AND 发布一条支付成功事件（ORDER_PAID）

#### Scenario: 重复成功回调

- GIVEN 支付单已 `SUCCESS`
- WHEN 再次收到 `success=true` 回调
- THEN 返回当前状态 `SUCCESS`
- AND 不再发布新的支付成功事件

#### Scenario: 回调失败

- GIVEN 支付单处于 `INIT`
- WHEN 渠道回调 `success=false`
- THEN 支付单状态变为 `FAILED`
- AND 不发布支付成功事件

#### Scenario: 支付单不存在

- GIVEN 支付单号不存在
- WHEN 收到该支付单号的回调
- THEN 返回「支付单不存在」业务错误

### Requirement: 支付成功驱动订单变为已支付

订单服务 SHALL 在消费支付成功事件后，把对应的 `PENDING_PAYMENT` 订单推进到 `PAID`，并确认（`CONFIRMED`）该订单的库存预扣。

#### Scenario: 支付成功

- GIVEN 订单处于 `PENDING_PAYMENT`，其支付单回调成功
- WHEN 订单服务消费 ORDER_PAID 事件
- THEN 订单状态变为 `PAID`
- AND 该订单的预扣库存状态变为 `CONFIRMED`

#### Scenario: 订单状态不允许支付（已取消）

- GIVEN 订单已是 `CANCELLED`
- WHEN 收到该订单的支付成功事件
- THEN 订单状态保持 `CANCELLED`，不做迁移

#### Scenario: 支付与超时并发

- GIVEN 订单处于 `PENDING_PAYMENT`，支付成功事件与超时检查并发到达
- WHEN 两者并发处理
- THEN 只有一个迁移成功（`PAID` 或 `CANCELLED`）
- AND 不会出现「订单已取消但库存被确认」或「订单已支付却回补库存」

#### Scenario: 支付成功事件重复投递

- GIVEN 该订单已处理过同一条支付成功事件
- WHEN 消息再次投递
- THEN 直接跳过，不重复确认库存

### Requirement: 支付单查询

系统 SHALL 支持按支付单号查询支付单，以及按订单号列出该订单的支付单。

#### Scenario: 按支付单号查询

- GIVEN 已存在支付单号 P
- WHEN 调用 `GET /api/payments/{payNo}`
- THEN 返回该支付单的订单号、金额、状态

#### Scenario: 按订单号查询

- GIVEN 订单 O 有 1 条支付单
- WHEN 调用 `GET /api/payments?orderNo=O`
- THEN 返回该订单的支付单列表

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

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

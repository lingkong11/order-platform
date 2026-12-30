# 消息可靠性 Specification

## Purpose

跨服务事件的可靠发布、幂等消费与失败重试：业务数据与待发事件同事务写入（Outbox），失败可重试，重复可去重。

## Requirements

### Requirement: 事务性 Outbox 发布

业务数据变更与其对应的待发送事件 SHALL 在同一个本地事务中写入；事件由投递任务异步发送到消息队列。

#### Scenario: 订单创建后产生待投递事件

- GIVEN 创建订单成功
- WHEN 查询本地消息表
- THEN 存在一条与该订单对应的待发送事件记录（ORDER_CREATED）
- AND 该记录与订单在同一事务中写入（订单回滚则记录也不存在）

#### Scenario: 事件投递成功

- GIVEN 本地消息表中存在一条待发送记录
- WHEN 投递任务发送成功
- THEN 该记录被标记为已发送，不再重复投递

### Requirement: 投递失败重试与死信标记

系统 SHALL 对投递失败的消息按指数退避重试（间隔 5s × 2^(n-1)），超过最大重试次数后标记为 `DEAD` 并记录错误日志。

#### Scenario: 投递失败后重试

- GIVEN 一条待发送消息
- WHEN 投递失败
- THEN 记录保持待发送状态，并设置了下次重试时间（间隔按退避递增）

#### Scenario: 超过最大重试次数

- GIVEN 一条消息已失败重试达到最大次数（默认 5 次）
- WHEN 再次投递失败
- THEN 该记录被标记为 `DEAD`，并输出错误日志

### Requirement: 消费幂等

同一消息（以 `messageId` 标识）被重复消费时，业务效果 SHALL 只发生一次。

#### Scenario: 重复消费同一条消息

- GIVEN 消息 M 已被成功消费一次
- WHEN M 再次被投递
- THEN 消费方跳过该消息，业务状态不变

### Requirement: 事件主题

系统 SHALL 定义并使用以下事件主题：`ORDER_CREATED`、`ORDER_TIMEOUT_CHECK`、`ORDER_CANCELLED`、`ORDER_PAID`、`ORDER_PAID_CONFIRMED`。

#### Scenario: 关键节点发布对应事件

- GIVEN 订单被创建、被取消、进入支付成功确认
- WHEN 对应操作完成
- THEN 分别产生 `ORDER_CREATED`、`ORDER_CANCELLED`、`ORDER_PAID_CONFIRMED` 事件记录
- AND 支付成功后由支付服务产生 `ORDER_PAID` 事件记录
- AND 下单成功后产生一条延迟的 `ORDER_TIMEOUT_CHECK` 事件

### Requirement: 退款事件主题

系统 SHALL 在退款单创建成功后通过 Outbox 发布 `ORDER_REFUNDED` 事件，载荷包含 `refundNo / orderNo / payNo / amount`；order-service SHALL 幂等消费该事件。

#### Scenario: 退款成功后产生待投递事件

- GIVEN 支付单 P 退款 1000 分成功
- WHEN 退款事务提交
- THEN `t_outbox` 中存在 1 条 `topic=ORDER_REFUNDED`、状态 PENDING 的记录
- AND payload 含 `refundNo/orderNo/payNo/amount`

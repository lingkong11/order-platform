## ADDED Requirements

### Requirement: 退款事件主题

系统 SHALL 在退款单创建成功后通过 Outbox 发布 `ORDER_REFUNDED` 事件，载荷包含 `refundNo / orderNo / payNo / amount`；order-service SHALL 幂等消费该事件。

#### Scenario: 退款成功后产生待投递事件

- GIVEN 支付单 P 退款 1000 分成功
- WHEN 退款事务提交
- THEN `t_outbox` 中存在 1 条 `topic=ORDER_REFUNDED`、状态 PENDING 的记录
- AND payload 含 `refundNo/orderNo/payNo/amount`

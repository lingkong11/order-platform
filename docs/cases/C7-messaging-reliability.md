# C7 消息可靠性

## 场景（业务里发生了什么）

订单创建、取消、支付成功、支付确认等事件要通过 MQ 在服务间传递：网络抖动、Broker 重启、消费端重启、同一个消息被投递多次都可能发生。

## 问题（为什么会坏）

| 故障 | 后果 | 解法 |
| --- | --- | --- |
| 本地事务成功但消息没发出去 | 下游永远收不到（订单已付但库存没确认） | Transactional Outbox：业务与 `t_outbox` 同事务写；`OutboxRelay` 异步投递 |
| 发送失败 / Broker 不可用 | 消息丢失 | 指数退避重试；超过 `max-retry` → `DEAD` + error 日志（可告警/重放） |
| 同一消息被投递多次 | 重复扣款 / 重复确认 / 重复回补 | 消费幂等：`t_consumed_message(PK message_id)` 去重 + 业务 CAS 兜底 |
| 重复 / 乱序到达 | 状态机非法迁移 | 状态机 CAS（`WHERE status = from`）直接丢弃非法迁移 |
| 消息堆积 | 消费延迟 | 关注消费 lag（M6 指标） |

## 实现

- `common/outbox`：`OutboxService.enqueue(topic, payload)` 只插入 `t_outbox(PENDING, retry_count=0, next_retry_at=now)`，不发送。
- 各服务 `OutboxRelay`（`@Scheduled(fixedDelayString=...)`）：扫 `PENDING 且 next_retry_at <= now` 的前 50 条 → `rocketMQTemplate.syncSend` → 成功则 `SENT`（`WHERE status='PENDING'` 幂等）；异常进 `handleFailure`：
  - `retry = retry_count + 1`；
  - `retry > max-retry` → `DEAD`（error 日志）；
  - 否则 `next_retry_at = now + baseBackoffSeconds * 2^(retry-1)`（封顶 2^10 倍）。
- 消费端：`t_consumed_message` 先查后处理、处理完 `markProcessed`（同一事务）；「已处理」直接返回；业务 CAS 再兜底。

## 验证

```bash
mvn -pl order-service -am test -Dtest=OutboxRelayFailureTest,HandleOrderPaidCmdExeTest,HandleOrderTimeoutCmdExeTest
mvn -pl payment-service -am test -Dtest=PaymentCallbackConcurrencyTest
```

- `OutboxRelayFailureTest`（H2 真实 outbox 表 + mock RocketMQ，4 个用例）：
  - MQ 抛异常 → `PENDING`、`retry_count=1`、`next_retry_at > now`；
  - `retry_count=5`（=max）再失败 → `DEAD`、`retry_count=6`，之后 relay 不再交互 MQ；
  - MQ 恢复 → 下一轮 `SENT`（`retry_count` 保留为 2），且 payload 原样投递；
  - `next_retry_at` 未到 → 跳过不投递。
- `PaymentCallbackConcurrencyTest`：16 线程并发回调同一支付单 → 只有 1 条 `ORDER_PAID` outbox、状态 `SUCCESS`（「至少一次投递」的源头保证只有一条事件）。
- 消费幂等：`HandleOrderPaidCmdExeTest` / `HandleOrderTimeoutCmdExeTest` 覆盖「同一 messageId 重复投递只生效一次」。

## 边界（不适用的场景、代价）

- 至少一次语义：极端情况下仍可能重复投递（relay 发送成功但更新 `SENT` 前崩溃），因此下游必须幂等。
- 顺序：同一订单的多个事件不保证跨 topic 顺序，靠状态机 CAS 丢弃非法迁移；需要严格顺序时用 `orderNo` 作顺序消息 sharding key。
- `t_outbox` 会膨胀：`SENT` 行需要定期清理/归档（生产建议按天清理 7 天前的 SENT）。
- `DEAD` 只有日志没有告警通道，生产应接告警并支持按 `message_id` 重放。

## 思考题

1. 为什么 Outbox 表更新 `SENT` 时要带 `WHERE status = 'PENDING'`？去掉会怎样？
2. 若要「outbox 清理任务」，如何保证不删除尚未被消费的消息？（提示：outbox 只知道已发送，不知道已消费。）

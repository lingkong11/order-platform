# C6 分布式事务

## 场景（业务里发生了什么）

一次下单横跨三个服务：order 落单 → inventory 预扣库存 → 支付成功后 inventory 确认。任何一步都可能失败、超时或「请求成功但响应丢失」。

## 问题（为什么会坏）

- 订单写成功而库存预扣失败（或反之）→ 数据不一致：有单无货 / 有货无单；
- order 事务回滚但 inventory 已预扣成功 → 库存永久占用；
- 支付成功事件丢了 → 订单永远停在待支付。

## 方案对比

| 方案 | 一致性 | 性能 | 复杂度 | 适用 |
| --- | --- | --- | --- | --- |
| XA / 2PC（Seata AT） | 强一致 | 低（全局锁） | 中（需 TC） | 内部短事务 |
| TCC | 强一致 | 中 | 高（三接口 + 幂等 + 悬挂处理） | 资金核心链路 |
| Saga | 最终一致 | 高 | 中（补偿链） | 长链路 |
| ✅ 本地消息表（Outbox）+ 补偿 + 幂等消费 | 最终一致 | 高 | 低 | 订单 / 库存 / 支付这种「先校验、后确认」 |

**为什么选它**：链路是「预扣（可回滚）→ 落单（可取消）→ 支付（事件驱动确认）」，每一步都需要幂等重试能力；XA 跨服务吞吐低且引入全局锁，不划算。

## 实现

- **正向**：`CreateOrderCmdExe` 在一个本地事务内：落单 + 状态流水 + `t_outbox(ORDER_CREATED)` + `t_idempotent`；事务提交后再发延迟超时消息（失败由扫表兜底）。
- **失败补偿**：预扣成功后任何步骤抛异常 → 事务回滚（订单/明细/流水/outbox 全撤销）+ `inventory.release(orderNo)`（幂等）。
- **支付驱动**：payment 回调 CAS 成功 → `t_outbox(ORDER_PAID)` → order 消费（`t_consumed_message` 幂等 + `PENDING_PAYMENT→PAID` CAS）→ `inventory.confirm` → `t_outbox(ORDER_PAID_CONFIRMED)`。
- **支付 vs 超时**：两条路径都是 `WHERE status = 'PENDING_PAYMENT'` 的 CAS，数据库保证只有一个生效；失败方按幂等跳过。
- **消息可靠性**：`OutboxRelay` 定时扫 `PENDING` 发送 RocketMQ；失败指数退避（base × 2^(retry-1)），超过 `max-retry` 标 `DEAD` 并打 error 日志（见 C7）。

## 验证

```bash
mvn -pl order-service -am test -Dtest=OrderPaidVsTimeoutConcurrencyTest,OutboxRelayFailureTest,CreateOrderCmdExeTest
```

- **支付 vs 超时并发**（H2 真实 CAS + 10 轮竞态）：每轮订单终态 ∈ {PAID, CANCELLED} 且互不两立；每轮恰 1 条状态流水；库存 `confirm + release` 恰 1 次；每单恰 1 条 outbox 事件（`ORDER_PAID_CONFIRMED` 或 `ORDER_CANCELLED`）。
- **MQ 不可用注入**（`OutboxRelayFailureTest`，H2 真实 outbox 表 + mock RocketMQ）：发送抛异常 → `status=PENDING`、`retry_count=1`、`next_retry_at` 推后；`retry_count` 达到上限后再失败 → `DEAD` 且后续 relay 不再投递；MQ 恢复 → 下一轮 `SENT` 并保留 `retry_count`；未到 `next_retry_at` 的消息不会被提前投递。
- **预扣后失败补偿**（`CreateOrderCmdExeTest`）：CAS 落空 / 幂等记录冲突 → 断言 `inventory.release` 被调用一次（真实 Mapper 回滚见 C1 的并发测试：库存净占用 = 1）。

## 边界（不适用的场景、代价）

- 补偿动作是「尽力而为 + 幂等」，不保证 100% 立刻完成：依赖超时关单（扫表兜底）与对账任务收尾。
- `t_outbox` 与业务同库：跨库（分库后）需要每库独立 relay 或改用事务消息。
- 事件是「至少一次」：消费方必须幂等（`t_consumed_message` + 业务 CAS），不是 exactly-once。
- 长链路没有全局回滚：需要业务上可补偿（库存可回补、支付可退款）。

## 思考题

1. 如果把 `inventory.reserve` 改为消息驱动（下单先落单再异步预扣），一致性和用户体验会如何变化？
2. `DEAD` 消息应该怎么处理：人工重放、自动重放，还是触发对账？（提示：至少要能报警 + 可重放，重放必须幂等。）

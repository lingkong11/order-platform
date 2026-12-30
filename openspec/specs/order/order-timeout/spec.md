# 超时关单 Specification

## Purpose

订单在支付截止时间前未支付时自动关闭并释放库存；延迟消息与定时扫描双通道触发，超时处理幂等。

## Requirements

### Requirement: 超时未支付自动关单

系统 SHALL 在订单超过支付截止时间仍处于 `PENDING_PAYMENT` 时把订单关闭为 `CANCELLED`，释放该订单预扣的库存，并发布订单取消事件（原因为超时）。

#### Scenario: 截止时间到达且未支付

- GIVEN 一笔 `PENDING_PAYMENT` 订单，支付截止时间已过
- WHEN 超时检查被触发
- THEN 订单状态变为 `CANCELLED`
- AND 该订单预扣的库存被释放（可用库存增加）

#### Scenario: 已支付订单收到超时检查

- GIVEN 一笔状态为 `PAID` 的订单
- WHEN 收到该订单的超时检查
- THEN 订单状态保持不变
- AND 库存不回补

### Requirement: 超时检查的双通道触发

系统 SHALL 在支付截止时间点通过延迟消息触发一次超时检查，并 SHALL 周期性地扫描已过期且仍待支付的订单作为兜底，使延迟消息丢失时订单仍会被关闭。

#### Scenario: 延迟消息丢失时由扫描兜底

- GIVEN 某订单的延迟消息没有送达消息队列
- WHEN 定时扫描任务运行（每 10 秒一次）
- THEN 扫描到该过期未支付订单并完成关闭与库存释放

#### Scenario: 未到期的订单不被扫描关闭

- GIVEN 一笔 `PENDING_PAYMENT` 订单，支付截止时间尚未到达
- WHEN 定时扫描任务运行
- THEN 该订单保持 `PENDING_PAYMENT`

### Requirement: 超时处理幂等

系统 SHALL 保证同一订单的超时检查在重复到达（延迟消息重复投递、延迟消息与扫描同时命中）时只关闭一次、只释放一次库存。

#### Scenario: 同一订单超时检查重复到达

- GIVEN 该订单的超时已被处理过一次
- WHEN 同一订单的超时检查再次到达
- THEN 处理被跳过
- AND 库存不会被第二次回补

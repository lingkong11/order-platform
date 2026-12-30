# 下单幂等 Specification

## Purpose

同一创建订单请求（以 `Idempotency-Key` 标识）被重复或并发提交时，系统只创建一个订单并返回相同结果。

## Requirements

### Requirement: 同一幂等键只创建一个订单

系统 SHALL 保证携带相同 `Idempotency-Key` 的创建订单请求最多创建一个订单；重复请求返回首次创建订单的结果而不是新建订单。

#### Scenario: 重复提交同一幂等键

- GIVEN 已用幂等键 K 成功创建订单 O
- WHEN 再次携带同一个 K 调用 `POST /api/orders`
- THEN 返回订单 O（同一订单号）
- AND 订单总数不变

#### Scenario: 并发提交同一幂等键

- GIVEN 多个并发的创建请求携带同一个幂等键 K
- WHEN 它们同时到达
- THEN 只创建一笔订单
- AND 所有成功的响应返回同一个订单号

### Requirement: 幂等键不占用失败请求

系统 SHALL 只在订单创建成功时占用幂等键；失败的创建请求不占用该键，可用同一个键重试。

#### Scenario: 库存不足失败后重试

- GIVEN 用幂等键 K 下单因库存不足失败
- WHEN 库存恢复后再次用同一个 K 下单
- THEN 成功创建订单

### Requirement: 幂等键格式校验

系统 SHALL 拒绝长度超过 64 字符的 `Idempotency-Key`。

#### Scenario: 幂等键超长

- GIVEN `Idempotency-Key` 长度为 65 字符
- WHEN 调用 `POST /api/orders`
- THEN 返回参数错误（400），且不创建订单

### Requirement: 未携带幂等键的行为

系统 SHALL 在请求未携带 `Idempotency-Key` 时按普通请求处理，不去重。

#### Scenario: 连续两次无幂等键下单

- GIVEN 两个完全相同的下单请求都不带 `Idempotency-Key`
- WHEN 先后调用 `POST /api/orders`
- THEN 创建两笔相互独立的订单

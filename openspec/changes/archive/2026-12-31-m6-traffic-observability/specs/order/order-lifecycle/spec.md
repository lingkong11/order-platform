## ADDED Requirements

### Requirement: 下单接口限流

系统 SHALL 对下单接口做 QPS 限流（Sentinel 进程内规则，资源名 `order:create`，阈值可配置）；超过阈值 SHALL 快速失败返回 `B_RATE_LIMITED`（HTTP 429），不创建订单、不占用幂等键与库存。

#### Scenario: 超过阈值被限流

- GIVEN 限流阈值 QPS=1（测试配置）
- WHEN 同一秒内连续调用下单接口
- THEN 第 2 次起返回 `B_RATE_LIMITED`（429）
- AND 未创建订单

#### Scenario: 阈值内正常下单

- GIVEN 限流阈值 QPS=100
- WHEN 单次调用下单接口
- THEN 正常创建订单

## ADDED Requirements

### Requirement: 热点库存分桶

系统 SHALL 支持把单个 SKU 的可用库存拆分到 N 个桶（`t_stock_bucket`）；开启分桶（`bucket_count > 0`）时，预扣 SHALL 按订单号哈希选定起始桶并顺序探测其余桶做条件扣减，预扣记录 SHALL 记录命中的桶号，释放/回补 SHALL 回到原桶；并发预扣 SHALL 不超卖（桶余额不为负、成功数不超过总库存）。

#### Scenario: 分桶并发不超卖

- GIVEN SKU 开启 4 个桶，桶余额合计 10
- WHEN 50 个并发预扣各请求 1 件
- THEN 恰好 10 次成功
- AND 所有桶余额为 0 且无负数
- AND 每条预扣记录都记录了命中的 `bucket_no`

#### Scenario: 桶空时探测其余桶

- GIVEN 3 个桶余额为 [0, 5, 0]，起始桶为 0
- WHEN 预扣 2 件
- THEN 成功，命中桶 1，桶 1 余额变为 3

#### Scenario: 释放回原桶

- GIVEN 订单的一笔预扣命中桶 1、数量 2
- WHEN 释放该预扣
- THEN 桶 1 余额加 2，其余桶不变

### Requirement: 库存对账

系统 SHALL 提供库存对账能力：比对数据库权威库存与 Redis 缓存库存，不一致时在 `t_reconcile_diff` 记录一条 OPEN 差异（同一业务键只保留一条，更新为最新值）；差异消失后 SHALL 标记为 RESOLVED；Redis 中不存在该 SKU 的 key 时 SHALL 跳过（视为缓存未预热，不记差异）。

#### Scenario: 发现差异

- GIVEN SKU 1001 数据库可用库存 12，Redis 中为 15
- WHEN 执行对账
- THEN `t_reconcile_diff` 存在一条 `biz_type=STOCK, biz_id=1001, expected=12, actual=15, diff=3, status=OPEN`

#### Scenario: 重复对账不产生重复记录

- GIVEN 已存在 SKU 1001 的 OPEN 差异
- WHEN 再次对账且仍不一致（Redis 变为 14）
- THEN 仍然只有一条记录，actual=14、diff=2

#### Scenario: 差异恢复

- GIVEN 已存在 SKU 1001 的 OPEN 差异
- WHEN Redis 值与数据库一致后再对账
- THEN 该记录状态变为 RESOLVED

#### Scenario: Redis 无 key

- GIVEN Redis 中不存在 `stock:1002`
- WHEN 执行对账
- THEN 不产生差异记录

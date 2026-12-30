# 库存预扣 Specification

## Purpose

库存的预扣、确认、释放与查询：并发下不超卖、同一订单对同一 SKU 不重复占用、部分失败可回补。

## Requirements

### Requirement: 预扣库存不超卖

系统 SHALL 在预扣库存时保证可用库存不被扣成负数；任一商品可用库存不足时本次预扣失败并返回库存不足错误。

#### Scenario: 并发预扣不超卖

- GIVEN 某 SKU 可用库存为 N
- WHEN 并发预扣请求数大于 N
- THEN 预扣成功的请求数不超过 N
- AND 最终可用库存为 0，不为负数

#### Scenario: 单次预扣超过可用库存

- GIVEN 可用库存为 2，请求预扣 3 件
- WHEN 调用 `POST /api/inventory/reserve`
- THEN 返回库存不足业务错误
- AND 可用库存仍为 2

#### Scenario: SKU 不存在

- GIVEN 预扣的 SKU 没有库存记录
- WHEN 调用 `POST /api/inventory/reserve`
- THEN 返回库存记录不存在业务错误

### Requirement: 同一订单对同一 SKU 只预扣一次

系统 SHALL 保证同一订单对同一 SKU 的重复预扣不会重复扣减库存。

#### Scenario: 重复预扣

- GIVEN 订单 O 已成功预扣 SKU S
- WHEN 再次为订单 O 预扣 SKU S
- THEN 不重复扣减库存（可用库存不变）

#### Scenario: 已释放的预扣再次预扣

- GIVEN 订单 O 对 SKU S 的预扣已释放
- WHEN 再次为订单 O 预扣 SKU S
- THEN 返回预扣已释放的业务错误

### Requirement: 多 SKU 部分失败回补

系统 SHALL 在一次预扣涉及多个 SKU 且其中一个失败时，回补本次已成功预扣的其他 SKU 的库存。

#### Scenario: 第二个 SKU 库存不足

- GIVEN 订单 O 预扣 SKU A（库存充足）与 SKU B（库存不足）
- WHEN 调用 `POST /api/inventory/reserve`
- THEN 返回库存不足业务错误
- AND SKU A 的可用库存恢复到预扣前

### Requirement: 确认与释放

系统 SHALL 支持把订单的预扣从 `RESERVED` 推进到 `CONFIRMED`（支付成功后）或 `RELEASED`（取消 / 超时）；重复确认或重复释放不改变库存。

#### Scenario: 释放后库存回补

- GIVEN 订单 O 的预扣状态为 `RESERVED`
- WHEN 调用 `POST /api/inventory/release`
- THEN 预扣状态变为 `RELEASED`
- AND 对应 SKU 可用库存增加该订单预扣的数量

#### Scenario: 重复释放不重复回补

- GIVEN 订单 O 的预扣已 `RELEASED`
- WHEN 再次调用 release
- THEN 可用库存不再增加

#### Scenario: 确认预扣

- GIVEN 订单 O 的预扣状态为 `RESERVED`
- WHEN 调用 `POST /api/inventory/confirm`
- THEN 预扣状态变为 `CONFIRMED`

### Requirement: 库存查询

系统 SHALL 提供按 SKU 查询库存的接口，返回总库存与可用库存。

#### Scenario: 查询库存

- GIVEN 已存在 SKU S 的库存记录
- WHEN 调用 `GET /api/inventory/{skuId}`
- THEN 返回该 SKU 的总库存与可用库存

### Requirement: Redis 不可用时降级为数据库扣减

系统 SHALL 在库存缓存（Redis）出现异常或 key 缺失时，将本次预扣降级为纯数据库条件更新；只要数据库可用库存充足，预扣 SHALL 成功，且 SHALL 不会超卖。

#### Scenario: Redis 连接异常

- GIVEN 某 SKU 数据库可用库存为 10，Redis 不可用（执行 Lua 抛异常）
- WHEN 调用 `POST /api/inventory/reserve` 预扣 2 件
- THEN 预扣成功
- AND 数据库可用库存扣减为 8

#### Scenario: Redis key 缺失

- GIVEN 某 SKU 数据库可用库存为 10，Redis 中不存在 `stock:{skuId}`
- WHEN 调用 `POST /api/inventory/reserve` 预扣 2 件
- THEN 预扣成功（降级为数据库条件更新）
- AND 数据库可用库存扣减为 8

### Requirement: 退款回补已确认的预扣

系统 SHALL 提供 `POST /api/inventory/restock`：把订单已确认（CONFIRMED）的预扣记录改为 RELEASED 并回补数据库与 Redis 库存；重复调用 SHALL 不重复回补；未确认（RESERVED / 已释放）的记录 SHALL 不受影响。

#### Scenario: 全额退款后回补

- GIVEN 订单 O 的预扣记录为 CONFIRMED，数量 2，可用库存 8
- WHEN 调用 `POST /api/inventory/restock`（orderNo=O）
- THEN 预扣记录变为 RELEASED
- AND 可用库存回补为 10

#### Scenario: 重复 restock

- GIVEN 订单 O 的预扣记录已 RELEASED
- WHEN 再次调用 `restock`
- THEN 库存不再增加（幂等）

#### Scenario: 未确认的预扣不 restock

- GIVEN 订单 O 的预扣记录为 RESERVED
- WHEN 调用 `restock`
- THEN 记录仍为 RESERVED，库存不变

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

## ADDED Requirements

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

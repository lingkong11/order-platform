## ADDED Requirements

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

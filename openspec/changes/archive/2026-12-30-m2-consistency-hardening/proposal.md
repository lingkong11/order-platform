# Proposal

## Why

M1/M0 及此前功能都有单测，但**并发与故障场景只在 mock 层面验证过**：`t_idempotent` 唯一约束、`t_stock` 条件更新、`t_payment` CAS、`t_outbox` 重试都缺少「真 SQL + 真事务 + 多线程」的验证；`inventory-service` 声称「Redis 不可用降级 DB」，但实现只在 key 缺失（Lua 返回 -1）时降级，Redis 连接异常会直接失败。M2 把正确性从「单线程 mock」推进到「并发 + 故障注入」可复现实测。

## What Changes

- **行为修复**：`RedisStockCacheGatewayImpl.tryDeduct` 捕获 Redis 异常并降级为 `NO_KEY`（DB 条件更新兜底），与设计承诺一致；`refund` 原本已吞异常
- **测试基建**：三个服务各加 `H2Db` 测试夹具（H2 内存库 + MyBatis-Plus + Spring `TransactionTemplate`，不启动 Spring 容器、不依赖 Docker）+ `src/test/resources/h2/schema.sql`
- **并发/故障测试**（真实 SQL 与事务）：
  - order：同 `Idempotency-Key` 32 线程并发只建 1 单；支付 vs 超时并发只一方生效；`OutboxRelay` 投递失败重试 / 退避 / 超限 `DEAD`
  - inventory：库存 10、并发 50 次预扣恰 10 次成功（Redis 降级 + DB 条件更新）；Redis 异常降级为 `NO_KEY`
  - payment：同一支付单 16 线程并发回调只推进一次、只产生 1 条 `ORDER_PAID` outbox
- **文档**：`docs/cases/C1 C2 C6 C7` 按模板成文并记录实测结果；`DESIGN.md` 对应「验证」与差距表更新

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `inventory/stock-reservation`：新增「Redis 不可用时降级为数据库扣减」

## Impact

- 代码：`inventory-service` 的 `RedisStockCacheGatewayImpl`
- 测试依赖：三个服务新增 test scope `com.h2database:h2`
- 文档：`docs/cases/C1,C2,C6,C7.md`、`docs/DESIGN.md`

# Tasks

## 1. 行为修复

- [x] 1.1 `RedisStockCacheGatewayImpl.tryDeduct` 捕获异常 → `NO_KEY`（+ 单测）

## 2. 测试基建

- [x] 2.1 三个服务 pom 加 test scope `com.h2database:h2`
- [x] 2.2 `testsupport/H2Db`（H2 + MyBatis-Plus + TransactionTemplate）
- [x] 2.3 各服务 `src/test/resources/h2/schema.sql`

## 3. 并发与故障注入测试

- [x] 3.1 order：`CreateOrderIdempotencyConcurrencyTest`
- [x] 3.2 order：`OrderPaidVsTimeoutConcurrencyTest`
- [x] 3.3 order：`OutboxRelayFailureTest`
- [x] 3.4 inventory：`ReserveStockConcurrencyTest`
- [x] 3.5 payment：`PaymentCallbackConcurrencyTest`

## 4. 文档与收尾

- [x] 4.1 `docs/cases/C1 C2 C6 C7.md`
- [x] 4.2 更新 `DESIGN.md`（验证结果 / gap）、README 测试数
- [x] 4.3 delta 合并入 `openspec/specs/inventory/stock-reservation/spec.md`；归档 change


---

**完成记录（2026-12-30）**：H2 并发/故障注入测试全部落地并全绿（`CreateOrderIdempotencyConcurrencyTest` 32 线程同 key=1 单；`OrderPaidVsTimeoutConcurrencyTest` 10 轮互斥；`OutboxRelayFailureTest` 重试/DEAD/SENT；`ReserveStockConcurrencyTest` 库存 10/50 线程=10 成功；`PaymentCallbackConcurrencyTest` 16 线程=1 条 ORDER_PAID）。Redis 异常降级 `NO_KEY` 修复 + 单测。文档：`docs/cases/C1 C2 C6 C7`，delta 已合入 `specs/inventory/stock-reservation`。全套 139 测试绿。

# C8 取消 / 退款与库存回补

## 场景（业务里发生了什么）

- 未支付订单：用户取消，或超过支付截止时间被超时关单；
- 已支付订单：用户申请退款，可能是**全额**也可能是**部分**（如部分商品缺货、协商补偿）；
- 退款请求可能被客户端重试、并发重复提交。

## 问题（为什么会坏）

- 取消回补不幂等 → 同一订单并发「取消 + 超时」把库存加两次 → 超卖；
- 退款不限额度 → 1000 元的单退 1500 元；
- 并发部分退款（各退 600）都通过「查已退金额」校验 → 超退；
- 退款后库存怎么处理没有规则：已支付订单的库存是 `CONFIRMED`（实扣），取消用的 `release` 不会动它；
- 重复提交退款请求 → 多笔退款单。

## 规则（最终确定）

| 场景 | 订单 | 库存 | 依据 |
| --- | --- | --- | --- |
| 取消 / 超时（`PENDING_PAYMENT`） | `CANCELLED` | `release`：`RESERVED → RELEASED`，回补 DB + Redis | 未支付，预扣只是占用 |
| 全额退款（`PAID`，累计退款 = 应付） | `REFUNDED`（reason `REFUND`） | `restock`：`CONFIRMED → RELEASED`，回补 DB + Redis | 已付未发，库存可再售 |
| 部分退款（累计 < 应付） | 保持 `PAID`，`refunded_amount` 累计 | 不回补 | 货已确认占用 |
| 已发货 / 已完成 | 拒绝（状态机不允许） | — | 属退货流程（S13） |

## 实现

**payment-service（退款单）**
- 表 `t_refund`：`uk(refund_no)`、`uk(pay_no, idem_key)`、`idx(order_no)`；`t_payment.refunded_amount` 记录累计已退。
- `RefundPaymentCmdExe`（单事务）：
  1. 参数校验 → 查支付单（不存在 `B_PAYMENT_NOT_FOUND`；非 SUCCESS `B_PAYMENT_STATUS_INVALID`）；
  2. `Idempotency-Key`（可选）命中 `(pay_no, idem_key)` → 直接返回已存在退款单；
  3. 聚合校验 `Payment.canRefund(amount)`（`SUCCESS` 且 `refunded + amount <= amount`）；
  4. **原子占用额度**：`UPDATE t_payment SET refunded_amount = refunded_amount + ? WHERE pay_no=? AND status='SUCCESS' AND refunded_amount + ? <= amount`；影响 0 行 → `B_REFUND_AMOUNT_EXCEEDED`；
  5. `t_refund(SUCCESS)` 落库 + outbox `ORDER_REFUNDED{refundNo, orderNo, payNo, amount}`；
- 同一幂等键并发：`uk(pay_no, idem_key)` 冲突抛 `DuplicateKeyException` → 事务回滚（含额度占用）→ `PaymentController` 捕获后按 `(payNo, idemKey)` 重查返回首笔退款单。
- 聚合：`Refund`（`INIT → SUCCESS / FAILED`，mock 渠道同步成功）。

**order-service（订单退款）**
- `OrderStatus` 增加 `REFUNDED`（仅 `PAID → REFUNDED`）；`Order.applyRefund(amount)` 累计并在等于应付时迁移；`t_order.refunded_amount`。
- `HandleOrderRefundedCmdExe`（消费 `ORDER_REFUNDED`，`t_consumed_message` 幂等）：非 PAID → 记录 + 确认；`refunded + amount > total` → 记录 + 确认；条件累计 `UPDATE ... WHERE status='PAID' AND refunded_amount + ? <= total_amount`；若全额 → CAS `PAID → REFUNDED`（reason `REFUND`，写状态流水）→ `inventory.restock(orderNo)`。

**inventory-service（回补）**
- `POST /api/inventory/restock` → `RestockStockCmdExe`：仅 `CONFIRMED` 记录 CAS 为 `RELEASED`，抢到迁移才 `stock.restore` + `cache.refund`；`RESERVED`/`RELEASED` 不动；重复调用幂等。

## 验证

```bash
mvn -pl payment-service -am test -Dtest=RefundPaymentCmdExeTest,RefundConcurrencyTest
mvn -pl order-service -am test -Dtest=HandleOrderRefundedCmdExeTest,OrderTest
mvn -pl inventory-service -am test -Dtest=RestockStockCmdExeTest,ReleaseStockCmdExeTest
```

| 用例 | 结果 |
| --- | --- |
| 全额退款 → `SUCCESS` + `ORDER_REFUNDED`（amount=全额） | ✅ `RefundPaymentCmdExeTest.refund_full` |
| 部分退款累计 ≤ 实付 | ✅ `refund_partial` |
| 超可退金额 → `B_REFUND_AMOUNT_EXCEEDED`，不占额度/不落单/不发事件 | ✅ `refund_exceedsRefundable` |
| 非 SUCCESS 支付单退款 → `B_PAYMENT_STATUS_INVALID` | ✅ `refund_notPaid` |
| 幂等键命中 → 返回同一退款单，不重复占额度/发事件 | ✅ `refund_idempotentKeyHit` |
| **并发**：1000 分支付单，20 线程各退 100（不同 key）→ 恰 10 成功、`refunded_amount=1000`、10 条 `ORDER_REFUNDED` | ✅ `RefundConcurrencyTest`（H2 真实 SQL） |
| **并发**：16 线程同 `Idempotency-Key` → 仅 1 笔退款单、额度只占 300、1 条事件、所有响应同一 `refundNo` | ✅ `concurrentSameIdemKey_onlyOneRefund` |
| 订单全额退款 → `REFUNDED` + reason `REFUND` 流水 + `restock` | ✅ `HandleOrderRefundedCmdExeTest.refund_full_transitionsToRefunded` |
| 订单部分退款 → 保持 `PAID`，不 `restock` | ✅ `refund_partial_keepsPaid` |
| 重复事件 → 不重复累计 | ✅ `refund_duplicateMessage` |
| 非 PAID / 超额事件 → 记录并确认消费（不无限重试） | ✅ `refund_nonPaidIgnored` / `refund_exceedsRemainingIgnored` |
| `restock`：CONFIRMED → RELEASED 回补；RESERVED/RELEASED 不动；CAS 落空不回补；重复调用幂等 | ✅ `RestockStockCmdExeTest`（6 例） |
| 取消并发只回补一次（`releaseIfReserved` CAS） | ✅ `ReleaseStockCmdExeTest.release_casLost_noRestore` |

## 边界（不适用的场景、代价）

- 退款是 mock 同步成功；真实渠道应 `INIT → 异步回调 → SUCCESS`（`FAILED` 与状态机已预留，但「额度占用后失败要释放」尚未实现，接真实渠道时必须补）。
- 已发货后退款走退货入库流程（S13），当前状态机直接拒绝 `SHIPPED → REFUNDED`。
- 事件丢失时订单停在 `PAID` 且库存未回补：依赖 outbox 重试 + 对账任务（M4）兜底。
- `ADD` 侧不做「累计已退」重算：信任 `refunded_amount` 条件更新，防止乱序/重复事件造成超退；对账时应校验 `t_payment.refunded_amount == SUM(t_refund.amount WHERE SUCCESS)`。

## 思考题

1. 为什么退款额度要用 `t_payment.refunded_amount` 条件更新，而不是先 `SELECT SUM(amount) FROM t_refund` 再判断？
2. 同一幂等键并发时，为什么必须让 `DuplicateKeyException` 把整个事务回滚，而不能在事务内捕获后直接返回？
3. 如果订单已 `PAID` 且 `refunded_amount = 300`，此时又收到一笔 700 的退款事件，订单迁到 `REFUNDED` 后还能再退款吗？状态机如何保证？

# Design

## Context

- 现有：payment `PaymentCallbackCmdExe` 只按 `payNo` 做 `INIT → SUCCESS/FAILED` 的 CAS 并发 `ORDER_PAID`；order `HandleOrderPaidCmdExe` 不校验金额；无退款。
- 约束：mock 支付渠道（不接真实渠道），但签名/金额校验必须是真实现，不能是摆设。

## Goals / Non-Goals

**Goals**：回调伪造、重放（过期）、金额篡改都被拒绝；部分/全额退款有幂等与并发上限保护；订单与库存的逆向规则清晰且可测。

**Non-Goals**：不对接真实渠道 SDK；不做异步退款对账/退款回调；不做「已发货后退货入库」（留给 S13 履约，文档说明边界）；不改动 `t_order.total_amount` 语义（仍为应付金额）。

## Decisions

### D1：回调协议与验签

请求：`POST /api/payments/{payNo}/callback`，body `{"amount": 599900, "success": true, "timestamp": 1790000000, "sign": "<hex>"}`

- 待签串：`payNo + "|" + amount + "|" + success + "|" + timestamp`
- 算法：`HMAC-SHA256(secret, 待签串)`，输出小写 hex；比较用 `MessageDigest.isEqual`（常量时间，防时序侧信道）
- 时间窗：`|now - timestamp| <= 300s`（`payment.callback.window-seconds`），超出 → `B_CALLBACK_EXPIRED`（防重放；`t_payment` 状态 CAS 仍保证同一回调只生效一次）
- 密钥：`payment.callback.secret`（yml 直接值，演示用默认值；生产由环境注入）
- 分层：domain 定义 `CallbackSignerGateway { boolean verify(...) }`，infrastructure `HmacCallbackSigner` 实现（`@Value` 注入 secret/window）；`PaymentCallbackCmdExe` 先验签→查单→校验金额→CAS

校验顺序：验签（含时间窗）→ 支付单存在 → `amount == payment.amount` → 状态幂等判断 → CAS。

### D2：退款模型（`t_refund`）

```
id BIGINT PK, refund_no VARCHAR(32) UK, pay_no, order_no, amount BIGINT, status VARCHAR(20),
idem_key VARCHAR(64), reason VARCHAR(255), created_at, updated_at
UNIQUE KEY uk_pay_idem (pay_no, idem_key), KEY idx_order_no (order_no)
```

- 状态：`INIT → SUCCESS`（mock 渠道同步成功；保留 `FAILED` 供后续异步渠道）
- 流程（单事务）：校验参数 → 查支付单（不存在 `B_PAYMENT_NOT_FOUND`；非 SUCCESS → `B_PAYMENT_STATUS_INVALID`）→ 幂等键命中 `(pay_no, idem_key)` 直接返回已存在退款单 → CAS 占用额度：
  `UPDATE t_payment SET refunded_amount = refunded_amount + ? WHERE pay_no=? AND status='SUCCESS' AND refunded_amount + ? <= amount`（失败 → `B_REFUND_AMOUNT_EXCEEDED`）→ 插入 `t_refund(SUCCESS)` → 写 outbox `ORDER_REFUNDED(refundNo, orderNo, payNo, amount)`
- 幂等：`Idempotency-Key` 请求头可选；未传时用生成的 `refund_no` 作 `idem_key`（即不跨请求去重，文档写明调用方应带 key）
- 为什么用 `t_payment.refunded_amount` CAS 而不是先查 SUM：并发部分退款（两张 600 分退 1000 分单）会双双通过校验 → 超退；单行条件更新是原子的，且幂等键唯一约束处理同请求重试

### D3：订单退款与库存回补规则

| 场景 | 订单 | 库存 | 说明 |
| --- | --- | --- | --- |
| 用户取消 / 超时（PENDING_PAYMENT） | → CANCELLED | `release`：RESERVED → RELEASED，回补 DB+Redis | 现有能力 |
| 全额退款（PAID，累计退款 = 应付） | → REFUNDED | `restock`：CONFIRMED → RELEASED，回补 DB+Redis | 已支付未发货，库存可再次售卖 |
| 部分退款（累计 < 应付） | 保持 PAID，`refunded_amount` 累计 | 不回补 | 货已确认占用 |
| 已发货/已完成退款 | 拒绝（状态机不允许） | — | 属于退货流程（S13） |

- order 消费 `ORDER_REFUNDED`：`t_consumed_message` 幂等 → `OrderGateway.addRefundedAmount(orderNo, amount)`（`WHERE order_no=? AND status='PAID' AND refunded_amount + ? <= total_amount`；否则 `B_REFUND_AMOUNT_EXCEEDED`）→ 若 `refundedAmount + amount == totalAmount` 则 CAS `PAID → REFUNDED`（reason `REFUND`）成功后调 `inventory.restock(orderNo)`；另写 outbox `ORDER_REFUND_CONFIRMED`? 不需要（无下游），只写状态流水
- 全额判定以 **order 自己的累计值** 为准（事件只带本次金额），避免重复/乱序事件导致误判
- inventory `restock`：复用 `t_stock_reservation`：仅对 `CONFIRMED` 记录 CAS → `RELEASED`，抢到迁移才回补（`stock.restore` + `cache.refund`），幂等

### D4：测试

- `HmacCallbackSignerTest`：签名/验签、篡改金额/成功标志/payNo 失败、过期
- `PaymentCallbackCmdExeTest`：验签失败/过期/金额不符/成功/重复/并发落空
- `RefundPaymentCmdExeTest`：全额、部分、超额、非 SUCCESS、幂等键命中、参数校验
- `RefundConcurrencyTest`（H2）：1000 分支付单，20 线程各退 100 分（不同幂等键）→ 恰 10 次成功、`refunded_amount=1000`、10 条 `ORDER_REFUNDED`；16 线程同幂等键 → 仅 1 条退款单
- order：`HandleOrderRefundedCmdExeTest`（部分/全额/重复/非 PAID）、`OrderTest` 新增 REFUNDED 迁移
- `PaymentCallbackConcurrencyTest` 改为带签名的真实流程（H2）

## Risks / Trade-offs

- 回调接口不向后兼容（mock 演示脚本需同步更新 `scripts/demo.sh`）
- 退款「同步成功」是 mock 语义；真实渠道应为 `INIT → 异步回调 → SUCCESS`，`t_refund` 的 `FAILED` 与状态机已预留
- 全额退款后库存回补依赖 order 收到事件；事件丢失时订单停在 PAID 且库存未回补——由 outbox 重试 + 对账兜底，文档记录

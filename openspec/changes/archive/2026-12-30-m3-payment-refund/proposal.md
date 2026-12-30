# Proposal

## Why

支付回调目前是「裸信任」的 mock 接口：不验签、不校验金额，任何人知道 `payNo` 就能把单标记为已支付；已支付订单没有退款能力，也没有「退款后库存怎么办」的明确规则。M3 补齐支付安全边界与逆向流程。

## What Changes

- **回调验签 + 时间窗**：`POST /api/payments/{payNo}/callback` 改为 JSON 体 `{amount, success, timestamp, sign}`；`sign = HMAC-SHA256(secret, payNo|amount|success|timestamp)`（hex），时间戳超出 ±300s 拒绝；签名错误 `B_SIGNATURE_INVALID`，过期 `B_CALLBACK_EXPIRED`
- **金额校验**：payment 校验回调金额 = 支付单金额（`B_PAYMENT_AMOUNT_MISMATCH`）；order 消费 `ORDER_PAID` 时校验金额 = 订单应付金额，不符则记录错误日志并 ack（不重试、不置为已支付）
- **退款单**：`t_refund`（`refund_no` 唯一、`uk(pay_no, idem_key)` 幂等、`amount`、`status`）；`POST /api/payments/{payNo}/refunds` 支持全额/部分退款；`t_payment.refunded_amount` 条件更新兜底并发累计 ≤ 实付；退款成功发 `ORDER_REFUNDED` 事件
- **订单退款**：`OrderStatus` 新增 `REFUNDED`（仅 `PAID → REFUNDED`）；`t_order.refunded_amount` 累计；全额退款 → `REFUNDED` + 调库存 `restock`；部分退款保持 `PAID`
- **库存回补规则**：取消（`PENDING_PAYMENT`）→ `release`（RESERVED → RELEASED）；全额退款（已支付未发货）→ `restock`（CONFIRMED → RELEASED，回补 DB + Redis）；部分退款不回补
- 文档：`docs/cases/C5`、`C8`；架构图/状态机/DDL/README 更新

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `payment/payment-callback`：回调必须带合法签名与金额；新增退款能力
- `order/order-lifecycle`：新增 `PAID → REFUNDED`
- `inventory/stock-reservation`：新增「退款回补已确认预扣」
- `platform/messaging-reliability`：新增主题 `ORDER_REFUNDED`

## Impact

- 表：新增 `t_refund`；`t_payment` 加 `refunded_amount`；`t_order` 加 `refunded_amount`
- API：回调请求体变化（破坏性，mock 接口）；新增退款接口、库存 `restock` 接口
- 配置：`payment.callback.secret` / `payment.callback.window-seconds`

# Tasks

## 1. common

- [x] 1.1 错误码 `B_SIGNATURE_INVALID` / `B_CALLBACK_EXPIRED` / `B_PAYMENT_AMOUNT_MISMATCH` / `B_REFUND_AMOUNT_EXCEEDED`
- [x] 1.2 `Topics.ORDER_REFUNDED` + `OrderRefundedEvent`
- [x] 1.3 `OrderStatus.REFUNDED`（PAID → REFUNDED）+ `StatusChangeReason.REFUND`

## 2. payment-service

- [x] 2.1 回调验签：`CallbackSignerGateway` + `HmacCallbackSigner`（HMAC-SHA256 + ±300s 时间窗）；`PaymentCallbackCmd` 增加 amount/timestamp/sign
- [x] 2.2 退款：`Refund` 聚合、`RefundGateway`、`PaymentGateway.reserveRefund`（CAS）、`RefundPaymentCmdExe`、`ListRefundsByPayNoQryExe`、controller 接口
- [x] 2.3 DDL：`t_refund`、`t_payment.refunded_amount`；H2 schema 同步
- [x] 2.4 测试：`HmacCallbackSignerTest`、回调/退款单测、`RefundConcurrencyTest`、`PaymentCallbackConcurrencyTest` 改为带签名

## 3. order-service

- [x] 3.1 `OrderStatus.REFUNDED`、`Order.applyRefund`、`StatusChangeReason.REFUND`、`OrderDO/Converter` 加 `refunded_amount`
- [x] 3.2 `OrderGateway.addRefundedAmount`（条件累计）、`InventoryGateway.restock`、`OrderRefundedConsumer`、`HandleOrderRefundedCmdExe`
- [x] 3.3 `HandleOrderPaidCmdExe` 金额校验（不符：error 日志 + ack）
- [x] 3.4 测试：`HandleOrderRefundedCmdExeTest`、`HandleOrderPaidCmdExeTest` 金额不符、`OrderTest` REFUNDED 迁移、`OrderGatewayImplTest` 累计

## 4. inventory-service

- [x] 4.1 `StockReservationGateway.restockIfConfirmed` + `RestockStockCmdExe` + `POST /api/inventory/restock`
- [x] 4.2 测试：`RestockStockCmdExeTest`

## 5. 收尾

- [x] 5.1 `scripts/demo.sh` 回调带签名；`docker/mysql/init.sql` 更新
- [x] 5.2 文档：`docs/cases/C5`、`C8`；architecture/README/DESIGN 更新
- [x] 5.3 delta 合并；归档；全套测试绿


---

**完成记录（2026-12-30）**：回调验签（HMAC-SHA256 + ±300s）+ 金额校验（payment/order 双层）；退款单 `t_refund` + `t_payment.refunded_amount` 条件更新（并发 20×100 恰 10 成功）+ 幂等键唯一约束（16 线程 = 1 笔）；订单 `REFUNDED` 状态 + `t_order.refunded_amount`；库存 `restock`（CONFIRMED → RELEASED）。全部测试绿：174 个（common 9 · order 74 · inventory 46 · payment 45）。文档：`docs/cases/C5`、`C8`；delta 已合入 4 个 spec。

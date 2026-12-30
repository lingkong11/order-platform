package com.lion.orderplatform.payment.app.dto;

/** 退款命令（amount 单位：分；idempotencyKey 来自 Idempotency-Key 请求头，可空）。 */
public record RefundPaymentCmd(String payNo, Long amount, String reason, String idempotencyKey) {
}

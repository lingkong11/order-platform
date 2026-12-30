package com.lion.orderplatform.common.dto;

/** 退款成功事件（payment-service -> order-service）：本次退款金额，单位分。 */
public record OrderRefundedEvent(String refundNo, String orderNo, String payNo, long amount) {
}

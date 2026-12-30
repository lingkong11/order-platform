package com.lion.orderplatform.common.dto;

/** 支付成功事件（payment-service -> order-service，经 RocketMQ 投递）。 */
public record OrderPaidMessage(String messageId, String orderNo, String payNo, Long amount) {
}

package com.lion.orderplatform.common.dto;

/** 创建支付单请求体。 */
public record CreatePaymentRequest(String orderNo, Long amount) {
}

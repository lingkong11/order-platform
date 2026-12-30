package com.lion.orderplatform.payment.app.dto;

/** 创建支付单命令。amount 单位：分。 */
public record CreatePaymentCmd(String orderNo, Long amount) {
}

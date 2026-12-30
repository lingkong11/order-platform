package com.lion.orderplatform.payment.app.dto;

/** 支付回调命令（mock 渠道回调）。 */
public record PaymentCallbackCmd(String payNo, boolean success) {
}

package com.lion.orderplatform.payment.app.dto;

/**
 * 支付回调命令（mock 渠道回调）。
 * sign = hex(HMAC-SHA256(secret, payNo|amount|success|timestamp))，timestamp 为秒级 Unix 时间戳。
 */
public record PaymentCallbackCmd(String payNo, boolean success, Long amount, Long timestamp, String sign) {
}

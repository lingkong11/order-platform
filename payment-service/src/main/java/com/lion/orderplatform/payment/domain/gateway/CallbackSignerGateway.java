package com.lion.orderplatform.payment.domain.gateway;

/**
 * 支付回调签名校验（实现方负责密钥、算法与时间窗）。
 */
public interface CallbackSignerGateway {

    /** 时间戳是否在允许的时间窗内（防重放）。 */
    boolean isWithinWindow(long timestampSeconds);

    /** 校验回调签名（常量时间比较）；不通过返回 false。 */
    boolean verifySignature(String payNo, long amount, boolean success, long timestampSeconds, String sign);
}

package com.lion.orderplatform.payment.domain.payment;

/** 退款单状态：INIT → SUCCESS / FAILED（mock 渠道同步成功；FAILED 供后续异步渠道）。 */
public enum RefundStatus {
    INIT,
    SUCCESS,
    FAILED
}

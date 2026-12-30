package com.lion.orderplatform.order.domain.order;

/**
 * 订单状态变更原因（写入状态流水）。
 */
public enum StatusChangeReason {
    /** 下单成功：CREATED → PENDING_PAYMENT */
    CREATE,
    /** 支付成功：PENDING_PAYMENT → PAID */
    PAYMENT,
    /** 用户取消 */
    USER_CANCEL,
    /** 超时关单 */
    TIMEOUT,
    /** 全额退款：PAID → REFUNDED */
    REFUND
}

package com.lion.orderplatform.common.enums;

/**
 * 订单状态机：
 * CREATED -> PENDING_PAYMENT -> PAID -> SHIPPED -> COMPLETED
 * 任一未支付状态（CREATED / PENDING_PAYMENT）可被取消或超时关闭 -> CANCELLED
 * 已支付未发货可全额退款 -> REFUNDED
 */
public enum OrderStatus {
    CREATED,
    PENDING_PAYMENT,
    PAID,
    SHIPPED,
    COMPLETED,
    CANCELLED,
    REFUNDED;

    public boolean canTransitionTo(OrderStatus target) {
        return switch (this) {
            case CREATED -> target == PENDING_PAYMENT || target == CANCELLED;
            case PENDING_PAYMENT -> target == PAID || target == CANCELLED;
            case PAID -> target == SHIPPED || target == REFUNDED;
            case SHIPPED -> target == COMPLETED;
            case COMPLETED, CANCELLED, REFUNDED -> false;
        };
    }
}

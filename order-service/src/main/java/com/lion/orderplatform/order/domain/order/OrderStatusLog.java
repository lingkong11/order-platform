package com.lion.orderplatform.order.domain.order;

import com.lion.orderplatform.common.enums.OrderStatus;

import java.time.LocalDateTime;

/**
 * 订单状态流水（不可变记录）：一次成功的状态迁移一行。
 */
public record OrderStatusLog(
        Long id,
        String orderNo,
        OrderStatus fromStatus,
        OrderStatus toStatus,
        StatusChangeReason reason,
        LocalDateTime createdAt
) {
}

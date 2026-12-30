package com.lion.orderplatform.order.app.dto;

import java.time.LocalDateTime;

/** 订单状态流水 DTO。 */
public record OrderStatusLogDTO(
        Long id,
        String orderNo,
        String fromStatus,
        String toStatus,
        String reason,
        LocalDateTime createdAt
) {
}

package com.lion.orderplatform.common.dto;

import java.time.LocalDateTime;
import java.util.List;

/** 订单响应体。 */
public record OrderResponse(
        Long id,
        String orderNo,
        Long userId,
        Long totalAmount,
        String status,
        LocalDateTime expireAt,
        LocalDateTime createdAt,
        List<OrderItemView> items
) {
    public record OrderItemView(Long skuId, String skuName, Long price, Integer qty) {
    }
}

package com.lion.orderplatform.order.app.dto;

import java.time.LocalDateTime;
import java.util.List;

/** 订单对外 DTO（应用层返回给 Controller）。金额单位：分。 */
public record OrderDTO(
        Long id,
        String orderNo,
        Long userId,
        Long totalAmount,
        Long originalAmount,
        Long discountAmount,
        Long userCouponId,
        String status,
        LocalDateTime expireAt,
        LocalDateTime createdAt,
        List<OrderItemView> items
) {
    public record OrderItemView(Long skuId, String skuName, Long price, Integer qty, Long discountAmount) {
    }
}

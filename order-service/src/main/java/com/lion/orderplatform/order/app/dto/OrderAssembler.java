package com.lion.orderplatform.order.app.dto;

import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;

import java.util.List;

/**
 * 领域对象 → DTO 转换。
 */
public final class OrderAssembler {

    private OrderAssembler() {
    }

    public static OrderDTO toDTO(Order order) {
        List<OrderDTO.OrderItemView> views = order.items().stream()
                .map(OrderAssembler::toItemView)
                .toList();
        return new OrderDTO(
                order.id(),
                order.orderNo(),
                order.userId(),
                order.totalAmount().cents(),
                order.originalAmount().cents(),
                order.discountAmount().cents(),
                order.userCouponId(),
                order.status().name(),
                order.expireAt(),
                order.createdAt(),
                views);
    }

    public static List<OrderDTO> toDTOList(List<Order> orders) {
        return orders.stream().map(OrderAssembler::toDTO).toList();
    }

    private static OrderDTO.OrderItemView toItemView(OrderItem item) {
        return new OrderDTO.OrderItemView(item.skuId(), item.skuName(), item.price().cents(), item.qty(), item.discountAmount());
    }
}

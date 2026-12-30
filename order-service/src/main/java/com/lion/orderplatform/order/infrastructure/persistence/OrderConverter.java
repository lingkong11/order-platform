package com.lion.orderplatform.order.infrastructure.persistence;

import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 领域对象 ↔ 数据对象 转换（手写，转换规则一眼可见；不使用 MapStruct）。
 */
public final class OrderConverter {

    private OrderConverter() {
    }

    public static OrderDO toDO(Order order) {
        OrderDO entity = new OrderDO();
        entity.setId(order.id());
        entity.setOrderNo(order.orderNo());
        entity.setUserId(order.userId());
        entity.setTotalAmount(order.totalAmount().cents());
        entity.setOriginalAmount(order.originalAmount().cents());
        entity.setDiscountAmount(order.discountAmount().cents());
        entity.setUserCouponId(order.userCouponId());
        entity.setStatus(order.status().name());
        entity.setRefundedAmount(order.refundedAmount());
        entity.setExpireAt(order.expireAt());
        entity.setCreatedAt(order.createdAt());
        entity.setUpdatedAt(LocalDateTime.now());
        return entity;
    }

    public static OrderItemDO toItemDO(String orderNo, OrderItem item) {
        OrderItemDO entity = new OrderItemDO();
        entity.setId(SnowflakeIdGenerator.id());
        entity.setOrderNo(orderNo);
        entity.setSkuId(item.skuId());
        entity.setSkuName(item.skuName());
        entity.setPrice(item.price().cents());
        entity.setQty(item.qty());
        entity.setDiscountAmount(item.discountAmount());
        return entity;
    }

    public static Order toDomain(OrderDO orderDO, List<OrderItemDO> itemDOs) {
        List<OrderItem> items = itemDOs == null ? List.of()
                : itemDOs.stream().map(OrderConverter::toItemDomain).toList();
        return new Order(
                orderDO.getId(),
                orderDO.getOrderNo(),
                orderDO.getUserId(),
                Money.of(orderDO.getTotalAmount()),
                OrderStatus.valueOf(orderDO.getStatus()),
                orderDO.getExpireAt(),
                orderDO.getCreatedAt(),
                items,
                orderDO.getRefundedAmount() == null ? 0L : orderDO.getRefundedAmount(),
                Money.of(orderDO.getOriginalAmount() == null ? orderDO.getTotalAmount() : orderDO.getOriginalAmount()),
                Money.of(orderDO.getDiscountAmount() == null ? 0L : orderDO.getDiscountAmount()),
                orderDO.getUserCouponId());
    }

    /** 只带订单本身（不带明细），用于扫描类场景。 */
    public static Order toDomain(OrderDO orderDO) {
        return toDomain(orderDO, List.of());
    }

    public static OrderItem toItemDomain(OrderItemDO entity) {
        return new OrderItem(entity.getSkuId(), entity.getSkuName(), Money.of(entity.getPrice()), entity.getQty(),
                entity.getDiscountAmount() == null ? 0L : entity.getDiscountAmount());
    }
}

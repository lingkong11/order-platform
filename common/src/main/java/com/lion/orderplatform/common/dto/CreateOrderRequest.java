package com.lion.orderplatform.common.dto;

import java.util.List;

/** 创建订单请求体。金额单位为「分」。 */
public record CreateOrderRequest(Long userId, List<OrderItemRequest> items) {

    public record OrderItemRequest(Long skuId, String skuName, Long price, Integer qty) {
    }
}

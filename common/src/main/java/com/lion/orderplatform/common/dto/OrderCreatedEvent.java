package com.lion.orderplatform.common.dto;

/** 订单已创建事件（outbox 投递，供下游消费）。 */
public record OrderCreatedEvent(String orderNo, Long userId, Long totalAmount) {
}

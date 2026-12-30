package com.lion.orderplatform.common.dto;

/** 订单已取消事件（超时关单 / 用户主动取消）。 */
public record OrderCancelledEvent(String orderNo, String reason) {
}

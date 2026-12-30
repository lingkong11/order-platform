package com.lion.orderplatform.order.app.dto;

/** 按用户分页查询订单。 */
public record ListOrdersQry(Long userId, int page, int size) {
}

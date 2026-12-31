package com.lion.orderplatform.order.app.dto;

/** 按用户游标分页查询订单（cursor 为不透明字符串，首页传 null）。 */
public record ListOrdersCursorQry(Long userId, String cursor, int size) {
}

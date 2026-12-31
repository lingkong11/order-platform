package com.lion.orderplatform.order.app.dto;

/** 游标解码后的定位值：(created_at 毫秒时间戳, id)。 */
public record OrderCursor(long createdAtMillis, long id) {
}

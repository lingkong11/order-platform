package com.lion.orderplatform.order.app.dto;

import java.util.List;

/**
 * 游标分页结果：items 本页；nextCursor 下一页游标（hasMore=false 时为 null）；hasMore 是否还有下一页。
 */
public record OrderCursorPage(List<OrderDTO> items, String nextCursor, boolean hasMore) {
}

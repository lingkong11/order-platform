package com.lion.orderplatform.order.app.dto;

import java.util.List;

/** 价格试算查询（与下单共用 PriceCalculator，不产生任何写操作）。 */
public record PricePreviewQry(Long userId, List<CreateOrderCmd.OrderItemCmd> items, Long userCouponId) {
}

package com.lion.orderplatform.order.app.dto;

import java.util.List;

/** 价格试算结果（单位：分）。couponUsable=false 表示传入的券不可用（金额按不带券计算）。 */
public record PricePreviewDTO(
        long originalAmount,
        long fullReduction,
        long couponDiscount,
        long discountAmount,
        long payableAmount,
        boolean couponUsable,
        List<Line> lines
) {
    public record Line(Long skuId, long subtotal, long discountAmount, long payable) {
    }
}

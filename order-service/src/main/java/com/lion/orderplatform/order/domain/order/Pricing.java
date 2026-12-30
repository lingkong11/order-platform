package com.lion.orderplatform.order.domain.order;

import java.util.List;

/**
 * 价格计算结果（单位：分）。payableAmount = max(0, original - fullReduction - couponDiscount)。
 * itemDiscounts 为按最大余数法分摊到各行的折扣（顺序与明细分入一致，合计 = discountAmount）。
 */
public record Pricing(
        long originalAmount,
        long fullReduction,
        long couponDiscount,
        long discountAmount,
        long payableAmount,
        List<Long> itemDiscounts
) {
}

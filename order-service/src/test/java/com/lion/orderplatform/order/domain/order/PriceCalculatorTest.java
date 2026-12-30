package com.lion.orderplatform.order.domain.order;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 优惠组合用例表（纯函数单测，覆盖：无优惠 / 满减边界 / 档位选择 / 券 / 叠加 / 封底 0 / 最大余数分摊）。
 */
class PriceCalculatorTest {

    private final PriceCalculator calculator = new PriceCalculator();

    private static OrderItem item(long skuId, long price, int qty) {
        return new OrderItem(skuId, "SKU-" + skuId, Money.of(price), qty);
    }

    private static PriceCalculator.CouponSpec coupon(long amount, long threshold) {
        return new PriceCalculator.CouponSpec(amount, threshold);
    }

    @Test
    @DisplayName("无优惠：未达满减门槛 -> 应付 = 原价")
    void noDiscount_belowThreshold() {
        Pricing p = calculator.calculate(List.of(item(1, 99_999, 1)), null);
        assertEquals(99_999, p.originalAmount());
        assertEquals(0, p.fullReduction());
        assertEquals(0, p.couponDiscount());
        assertEquals(0, p.discountAmount());
        assertEquals(99_999, p.payableAmount());
        assertEquals(List.of(0L), p.itemDiscounts());
    }

    @Test
    @DisplayName("满减边界：恰好 100000 -> 减 5000；99999 -> 不减")
    void fullReduction_boundary() {
        assertEquals(5_000, calculator.calculate(List.of(item(1, 100_000, 1)), null).fullReduction());
        assertEquals(0, calculator.calculate(List.of(item(1, 99_999, 1)), null).fullReduction());
    }

    @Test
    @DisplayName("多档满减：取满足门槛的最高一档，不叠加（600000 -> 50000）")
    void fullReduction_highestTierOnly() {
        Pricing p = calculator.calculate(List.of(item(1, 600_000, 1)), null);
        assertEquals(50_000, p.fullReduction());
        assertEquals(550_000, p.payableAmount());
    }

    @Test
    @DisplayName("仅优惠券：满 200000 减 20000")
    void couponOnly() {
        Pricing p = calculator.calculate(List.of(item(1, 250_000, 1)), coupon(20_000, 200_000));
        assertEquals(15_000, p.fullReduction()); // 250000 命中的是 200000 档
        assertEquals(20_000, p.couponDiscount());
        assertEquals(35_000, p.discountAmount());
        assertEquals(215_000, p.payableAmount());
    }

    @Test
    @DisplayName("满减 + 优惠券叠加（券门槛按原价判断）：600000 + 券(20000, 200000) -> 应付 530000")
    void fullReductionPlusCoupon() {
        Pricing p = calculator.calculate(List.of(item(1, 600_000, 1)), coupon(20_000, 200_000));
        assertEquals(50_000, p.fullReduction());
        assertEquals(20_000, p.couponDiscount());
        assertEquals(70_000, p.discountAmount());
        assertEquals(530_000, p.payableAmount());
    }

    @Test
    @DisplayName("券未达门槛：不抵扣")
    void couponBelowThreshold() {
        Pricing p = calculator.calculate(List.of(item(1, 150_000, 1)), coupon(20_000, 200_000));
        assertEquals(0, p.couponDiscount());
        assertEquals(5_000, p.fullReduction());
        assertEquals(145_000, p.payableAmount());
    }

    @Test
    @DisplayName("优惠超过原价：应付封底为 0，不为负")
    void discountExceedingOriginal_clampedAtZero() {
        Pricing p = calculator.calculate(List.of(item(1, 100_000, 1)), coupon(200_000, 0));
        assertEquals(0, p.payableAmount());
        assertEquals(100_000, p.discountAmount());
    }

    @Test
    @DisplayName("券抵扣不超过满减后的剩余应付")
    void couponCappedByRemainingPayable() {
        // 原价 100000 - 满减 5000 = 95000 剩余；券 200000 -> 只抵 95000
        Pricing p = calculator.calculate(List.of(item(1, 100_000, 1)), coupon(200_000, 0));
        assertEquals(95_000, p.couponDiscount());
        assertEquals(0, p.payableAmount());
    }

    @Test
    @DisplayName("最大余数分摊：两行 333 / 667，折扣 100 -> 33 / 67，合计 100")
    void allocation_largestRemainder() {
        List<OrderItem> items = List.of(item(1, 333, 1), item(2, 667, 1));
        List<Long> allocation = PriceCalculator.allocateDiscount(items, 1000, 100);
        assertEquals(List.of(33L, 67L), allocation);
        assertEquals(100L, allocation.stream().mapToLong(Long::longValue).sum());
    }

    @Test
    @DisplayName("最大余数分摊：三行等额 1/1/1，折扣 2 -> 1/1/0（余数相同靠前优先），合计 2")
    void allocation_equalRemainderTieBreaksByIndex() {
        List<OrderItem> items = List.of(item(1, 1, 1), item(2, 1, 1), item(3, 1, 1));
        List<Long> allocation = PriceCalculator.allocateDiscount(items, 3, 2);
        assertEquals(List.of(1L, 1L, 0L), allocation);
        assertEquals(2L, allocation.stream().mapToLong(Long::longValue).sum());
    }

    @Test
    @DisplayName("分摊性质：任意金额组合下 各行分摊之和 == 总折扣 且 每行分摊 <= 该行小计")
    void allocation_invariants() {
        List<List<OrderItem>> carts = List.of(
                List.of(item(1, 199, 3), item(2, 1, 1), item(3, 50, 7)),
                List.of(item(1, 1, 1)),
                List.of(item(1, 99999, 2), item(2, 33333, 3)));
        long[] discounts = {0, 1, 7, 100, 12345};
        for (List<OrderItem> items : carts) {
            long original = items.stream().mapToLong(i -> i.subtotal().cents()).sum();
            for (long d : discounts) {
                long discount = Math.min(d, original);
                List<Long> allocation = PriceCalculator.allocateDiscount(items, original, discount);
                assertEquals(discount, allocation.stream().mapToLong(Long::longValue).sum(),
                        "alloc sum must equal discount for " + original + "/" + discount);
                for (int i = 0; i < items.size(); i++) {
                    assertEquals(true, allocation.get(i) <= items.get(i).subtotal().cents(),
                            "alloc per line must not exceed subtotal");
                    assertEquals(true, allocation.get(i) >= 0);
                }
            }
        }
    }
}

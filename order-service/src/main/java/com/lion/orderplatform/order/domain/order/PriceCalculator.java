package com.lion.orderplatform.order.domain.order;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 价格计算纯函数：满减（取满足门槛的最高一档，不叠加）+ 优惠券（门槛按原价总额）+ 最低应付 0 + 最大余数分摊。
 * 试算与下单共用本类，保证「结算页看到的 = 提交后的」。
 */
public final class PriceCalculator {

    /** 满减档位（门槛分 -> 减分），按门槛升序；取满足条件的最高一档。 */
    private static final long[][] FULL_REDUCTION_TIERS = {
            {100_000L, 5_000L},
            {200_000L, 15_000L},
            {500_000L, 50_000L}
    };

    /** 优惠券抵扣规格（来自用户券快照）。 */
    public record CouponSpec(long amount, long threshold) {
    }

    public Pricing calculate(List<OrderItem> items, CouponSpec coupon) {
        long original = 0L;
        for (OrderItem item : items) {
            original += item.subtotal().cents();
        }
        long fullReduction = fullReduction(original);
        long couponDiscount = 0L;
        if (coupon != null && original >= coupon.threshold()) {
            // 券抵扣不超过满减后的剩余应付
            long remaining = Math.max(0L, original - fullReduction);
            couponDiscount = Math.min(coupon.amount(), remaining);
        }
        long payable = Math.max(0L, original - fullReduction - couponDiscount);
        long discount = original - payable;
        return new Pricing(original, fullReduction, couponDiscount, discount, payable,
                allocateDiscount(items, original, discount));
    }

    private static long fullReduction(long original) {
        long reduction = 0L;
        for (long[] tier : FULL_REDUCTION_TIERS) {
            if (original >= tier[0]) {
                reduction = tier[1];
            }
        }
        return reduction;
    }

    /**
     * 最大余数法分摊：先按占比取整，再把剩余的分按小数余数从大到小逐分分配（余数相同靠前的行优先）。
     * 保证各行分摊之和严格等于总折扣，且每行分摊不超过该行小计。
     */
    static List<Long> allocateDiscount(List<OrderItem> items, long original, long discount) {
        int n = items.size();
        List<Long> result = new ArrayList<>(n);
        if (n == 0 || original == 0L || discount == 0L) {
            for (int i = 0; i < n; i++) {
                result.add(0L);
            }
            return result;
        }
        long[][] parts = new long[n][2]; // [base, remainder]
        long allocated = 0L;
        for (int i = 0; i < n; i++) {
            long subtotal = items.get(i).subtotal().cents();
            long numerator = discount * subtotal;
            parts[i][0] = numerator / original;
            parts[i][1] = numerator % original;
            allocated += parts[i][0];
        }
        long remaining = discount - allocated;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        // 余数大者优先；余数相同按行序（稳定）
        java.util.Arrays.sort(order, Comparator.<Integer>comparingLong(i -> parts[i][1]).reversed()
                .thenComparingInt(i -> i));
        for (int k = 0; k < remaining; k++) {
            parts[order[k % n]][0]++;
        }
        for (int i = 0; i < n; i++) {
            result.add(parts[i][0]);
        }
        return result;
    }
}

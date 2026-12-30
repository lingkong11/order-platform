package com.lion.orderplatform.order.domain.coupon;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserCouponTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 12, 0);

    private static UserCoupon coupon(CouponStatus status, long threshold, LocalDateTime expireAt) {
        return new UserCoupon(9001L, 2001L, 1001L, 20_000, threshold, status, null, expireAt);
    }

    @Test
    @DisplayName("可用：UNUSED + 归属正确 + 未过期 + 达门槛")
    void usable() {
        assertTrue(coupon(CouponStatus.UNUSED, 200_000, NOW.plusDays(1)).isUsableBy(1001L, 200_000, NOW));
        assertTrue(coupon(CouponStatus.UNUSED, 200_000, NOW.plusDays(1)).isUsableBy(1001L, 500_000, NOW));
    }

    @Test
    @DisplayName("不可用：已使用 / 他人 / 已过期 / 未达门槛 / 恰好到期")
    void notUsable() {
        assertFalse(coupon(CouponStatus.USED, 0, NOW.plusDays(1)).isUsableBy(1001L, 999_999, NOW));
        assertFalse(coupon(CouponStatus.UNUSED, 0, NOW.plusDays(1)).isUsableBy(2002L, 999_999, NOW));
        assertFalse(coupon(CouponStatus.UNUSED, 0, NOW.minusSeconds(1)).isUsableBy(1001L, 999_999, NOW));
        assertFalse(coupon(CouponStatus.UNUSED, 200_000, NOW.plusDays(1)).isUsableBy(1001L, 199_999, NOW));
        assertFalse(coupon(CouponStatus.UNUSED, 0, NOW).isUsableBy(1001L, 999_999, NOW));
    }
}

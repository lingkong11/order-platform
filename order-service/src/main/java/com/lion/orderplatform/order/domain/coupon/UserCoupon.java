package com.lion.orderplatform.order.domain.coupon;

import java.time.LocalDateTime;

/**
 * 用户优惠券（满 threshold 减 amount；一次性使用）。
 */
public class UserCoupon {

    private final Long id;
    private final Long couponId;
    private final Long userId;
    private final long amount;
    private final long threshold;
    private final CouponStatus status;
    private final String usedOrderNo;
    private final LocalDateTime expireAt;

    public UserCoupon(Long id, Long couponId, Long userId, long amount, long threshold,
                      CouponStatus status, String usedOrderNo, LocalDateTime expireAt) {
        this.id = id;
        this.couponId = couponId;
        this.userId = userId;
        this.amount = amount;
        this.threshold = threshold;
        this.status = status;
        this.usedOrderNo = usedOrderNo;
        this.expireAt = expireAt;
    }

    /** 是否可被该用户用于该原价总额的订单：未使用、归属正确、未过期、达到门槛。 */
    public boolean isUsableBy(Long userId, long originalAmount, LocalDateTime now) {
        return status == CouponStatus.UNUSED
                && this.userId.equals(userId)
                && originalAmount >= threshold
                && (expireAt == null || now.isBefore(expireAt));
    }

    public Long id() {
        return id;
    }

    public Long couponId() {
        return couponId;
    }

    public Long userId() {
        return userId;
    }

    public long amount() {
        return amount;
    }

    public long threshold() {
        return threshold;
    }

    public CouponStatus status() {
        return status;
    }

    public String usedOrderNo() {
        return usedOrderNo;
    }

    public LocalDateTime expireAt() {
        return expireAt;
    }
}

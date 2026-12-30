package com.lion.orderplatform.order.domain.coupon;

/** 用户券状态：UNUSED → USED（核销），取消/超时退回 USED → UNUSED。 */
public enum CouponStatus {
    UNUSED,
    USED
}

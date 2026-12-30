package com.lion.orderplatform.order.domain.gateway;

import com.lion.orderplatform.order.domain.coupon.UserCoupon;

/**
 * 用户优惠券仓储。
 */
public interface UserCouponGateway {

    /** 按用户券 ID 查询；不存在返回 null。 */
    UserCoupon find(Long id);

    /**
     * CAS 核销：{@code UPDATE t_user_coupon SET status='USED', used_order_no=?, used_at=? WHERE id=? AND user_id=? AND status='UNUSED'}。
     *
     * @return true = 抢到核销；false = 已被其他订单使用（并发只成功一次）
     */
    boolean markUsed(Long id, Long userId, String orderNo);

    /** 取消/超时退券：{@code USED -> UNUSED}（按 used_order_no 定位），幂等。 */
    boolean releaseByOrderNo(String orderNo);
}

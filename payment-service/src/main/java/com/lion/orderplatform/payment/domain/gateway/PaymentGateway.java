package com.lion.orderplatform.payment.domain.gateway;

import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.payment.domain.payment.Payment;

import java.util.List;

/**
 * 支付单仓储。
 */
public interface PaymentGateway {

    void save(Payment payment);

    /** 按支付单号查询；payNo 为空或不存在返回 null。 */
    Payment findByPayNo(String payNo);

    /** CAS：仅当当前状态等于 {@code from} 时更新为 {@code to}；返回是否成功。 */
    boolean updateStatus(String payNo, PaymentStatus from, PaymentStatus to);

    /**
     * 原子占用退款额度：{@code UPDATE t_payment SET refunded_amount = refunded_amount + ? WHERE pay_no=? AND status='SUCCESS' AND refunded_amount + ? <= amount}。
     * 并发部分退款时只有能保持「累计退款 ≤ 实付」的请求才会成功。
     */
    boolean reserveRefund(String payNo, long refundAmount);

    /** 按订单号查询支付单（创建时间倒序）。 */
    List<Payment> findByOrderNo(String orderNo);
}

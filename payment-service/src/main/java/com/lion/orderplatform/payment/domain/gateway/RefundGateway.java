package com.lion.orderplatform.payment.domain.gateway;

import com.lion.orderplatform.payment.domain.payment.Refund;

import java.util.List;

/**
 * 退款单仓储。
 */
public interface RefundGateway {

    void save(Refund refund);

    /** 按支付单号 + 幂等键查退款单；不存在返回 null。 */
    Refund findByPayNoAndIdemKey(String payNo, String idemKey);

    /** 按支付单号查全部退款单（创建时间倒序）。 */
    List<Refund> findByPayNo(String payNo);
}

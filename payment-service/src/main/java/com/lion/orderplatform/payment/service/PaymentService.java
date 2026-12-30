package com.lion.orderplatform.payment.service;

import com.lion.orderplatform.common.dto.CreatePaymentRequest;
import com.lion.orderplatform.common.dto.PaymentResponse;

import java.util.List;

public interface PaymentService {

    PaymentResponse createPayment(CreatePaymentRequest request);

    /** 支付回调：INIT -> SUCCESS / FAILED，幂等；成功时通过 outbox 发布 ORDER_PAID 事件。 */
    PaymentResponse callback(String payNo, boolean success);

    PaymentResponse getByPayNo(String payNo);

    List<PaymentResponse> listByOrderNo(String orderNo);
}

package com.lion.orderplatform.payment.app;

import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;

import java.util.List;

public interface PaymentServiceI {

    PaymentDTO createPayment(CreatePaymentCmd cmd);

    /** 支付回调：INIT -> SUCCESS / FAILED，幂等；成功时通过 outbox 发布 ORDER_PAID 事件。 */
    PaymentDTO callback(PaymentCallbackCmd cmd);

    PaymentDTO getByPayNo(String payNo);

    List<PaymentDTO> listByOrderNo(String orderNo);
}

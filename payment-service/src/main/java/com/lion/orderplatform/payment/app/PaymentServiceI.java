package com.lion.orderplatform.payment.app;

import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.app.dto.RefundPaymentCmd;

import java.util.List;

public interface PaymentServiceI {

    PaymentDTO createPayment(CreatePaymentCmd cmd);

    /** 支付回调：INIT -> SUCCESS / FAILED，幂等；成功时通过 outbox 发布 ORDER_PAID 事件。 */
    PaymentDTO callback(PaymentCallbackCmd cmd);

    PaymentDTO getByPayNo(String payNo);

    List<PaymentDTO> listByOrderNo(String orderNo);

    /** 退款（全额 / 部分），幂等键见 {@link RefundPaymentCmd#idempotencyKey()}。 */
    RefundDTO refund(RefundPaymentCmd cmd);

    /** 幂等键冲突后按 (payNo, idemKey) 重查退款单；不存在返回 null。 */
    RefundDTO getRefundByIdemKey(String payNo, String idemKey);

    List<RefundDTO> listRefunds(String payNo);
}

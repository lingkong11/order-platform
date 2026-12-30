package com.lion.orderplatform.payment.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.payment.app.dto.PaymentAssembler;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 按支付单号查询。 */
@Component
@RequiredArgsConstructor
public class GetPaymentQryExe {

    private final PaymentGateway paymentGateway;

    public PaymentDTO execute(String payNo) {
        Payment payment = paymentGateway.findByPayNo(payNo);
        if (payment == null) {
            throw new BizException(ErrorCode.B_PAYMENT_NOT_FOUND);
        }
        return PaymentAssembler.toDTO(payment);
    }
}

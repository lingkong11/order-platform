package com.lion.orderplatform.payment.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.payment.app.dto.PaymentAssembler;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** 按订单号查询支付单列表。 */
@Component
@RequiredArgsConstructor
public class ListPaymentsByOrderQryExe {

    private final PaymentGateway paymentGateway;

    public List<PaymentDTO> execute(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo is required");
        }
        return PaymentAssembler.toDTOList(paymentGateway.findByOrderNo(orderNo));
    }
}

package com.lion.orderplatform.payment.app.impl;

import com.lion.orderplatform.payment.app.PaymentServiceI;
import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.app.dto.RefundPaymentCmd;
import com.lion.orderplatform.payment.app.executor.command.CreatePaymentCmdExe;
import com.lion.orderplatform.payment.app.executor.command.PaymentCallbackCmdExe;
import com.lion.orderplatform.payment.app.executor.command.RefundPaymentCmdExe;
import com.lion.orderplatform.payment.app.executor.query.GetRefundByIdemKeyQryExe;
import com.lion.orderplatform.payment.app.executor.query.ListRefundsByPayNoQryExe;
import com.lion.orderplatform.payment.app.executor.query.GetPaymentQryExe;
import com.lion.orderplatform.payment.app.executor.query.ListPaymentsByOrderQryExe;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 应用服务薄壳：只做用例转发。 */
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentServiceI {

    private final CreatePaymentCmdExe createPaymentCmdExe;
    private final PaymentCallbackCmdExe paymentCallbackCmdExe;
    private final GetPaymentQryExe getPaymentQryExe;
    private final ListPaymentsByOrderQryExe listPaymentsByOrderQryExe;
    private final RefundPaymentCmdExe refundPaymentCmdExe;
    private final GetRefundByIdemKeyQryExe getRefundByIdemKeyQryExe;
    private final ListRefundsByPayNoQryExe listRefundsByPayNoQryExe;

    @Override
    public PaymentDTO createPayment(CreatePaymentCmd cmd) {
        return createPaymentCmdExe.execute(cmd);
    }

    @Override
    public PaymentDTO callback(PaymentCallbackCmd cmd) {
        return paymentCallbackCmdExe.execute(cmd);
    }

    @Override
    public PaymentDTO getByPayNo(String payNo) {
        return getPaymentQryExe.execute(payNo);
    }

    @Override
    public List<PaymentDTO> listByOrderNo(String orderNo) {
        return listPaymentsByOrderQryExe.execute(orderNo);
    }

    @Override
    public RefundDTO refund(RefundPaymentCmd cmd) {
        return refundPaymentCmdExe.execute(cmd);
    }

    @Override
    public RefundDTO getRefundByIdemKey(String payNo, String idemKey) {
        return getRefundByIdemKeyQryExe.execute(payNo, idemKey);
    }

    @Override
    public List<RefundDTO> listRefunds(String payNo) {
        return listRefundsByPayNoQryExe.execute(payNo);
    }
}

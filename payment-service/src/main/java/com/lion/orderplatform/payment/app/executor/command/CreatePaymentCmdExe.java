package com.lion.orderplatform.payment.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentAssembler;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 创建支付单用例：生成 P 前缀支付单号，状态 INIT。 */
@Component
@RequiredArgsConstructor
public class CreatePaymentCmdExe {

    private final PaymentGateway paymentGateway;

    @Transactional(rollbackFor = Exception.class)
    public PaymentDTO execute(CreatePaymentCmd cmd) {
        if (cmd == null || cmd.orderNo() == null || cmd.orderNo().isBlank()
                || cmd.amount() == null || cmd.amount() < 0) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo and amount are required");
        }
        Payment payment = Payment.create(
                SnowflakeIdGenerator.id(),
                SnowflakeIdGenerator.no("P"),
                cmd.orderNo(),
                cmd.amount(),
                LocalDateTime.now());
        paymentGateway.save(payment);
        return PaymentAssembler.toDTO(payment);
    }
}

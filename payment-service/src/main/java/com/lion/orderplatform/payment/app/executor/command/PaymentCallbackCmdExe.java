package com.lion.orderplatform.payment.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.app.dto.PaymentAssembler;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.CallbackSignerGateway;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 支付回调用例：验签（含时间窗）→ 支付单存在 → 金额一致 → INIT → SUCCESS / FAILED（CAS，幂等）→ 成功时 outbox 发布 ORDER_PAID。
 */
@Component
@RequiredArgsConstructor
public class PaymentCallbackCmdExe {

    private static final Logger log = LoggerFactory.getLogger(PaymentCallbackCmdExe.class);

    private final PaymentGateway paymentGateway;
    private final OutboxService outboxService;
    private final CallbackSignerGateway callbackSignerGateway;

    @Transactional(rollbackFor = Exception.class)
    public PaymentDTO execute(PaymentCallbackCmd cmd) {
        if (cmd == null || cmd.payNo() == null || cmd.payNo().isBlank()
                || cmd.amount() == null || cmd.timestamp() == null
                || cmd.sign() == null || cmd.sign().isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "payNo, amount, timestamp and sign are required");
        }
        if (!callbackSignerGateway.isWithinWindow(cmd.timestamp())) {
            throw new BizException(ErrorCode.B_CALLBACK_EXPIRED);
        }
        if (!callbackSignerGateway.verifySignature(cmd.payNo(), cmd.amount(), cmd.success(), cmd.timestamp(), cmd.sign())) {
            throw new BizException(ErrorCode.B_SIGNATURE_INVALID);
        }

        Payment payment = paymentGateway.findByPayNo(cmd.payNo());
        if (payment == null) {
            throw new BizException(ErrorCode.B_PAYMENT_NOT_FOUND);
        }
        if (payment.amount() != cmd.amount()) {
            throw new BizException(ErrorCode.B_PAYMENT_AMOUNT_MISMATCH,
                    "callback amount " + cmd.amount() + " != payment amount " + payment.amount());
        }
        if (!payment.isInit()) {
            // 幂等：重复回调直接返回当前状态
            return PaymentAssembler.toDTO(payment);
        }

        PaymentStatus target = cmd.success() ? PaymentStatus.SUCCESS : PaymentStatus.FAILED;
        boolean updated = paymentGateway.updateStatus(cmd.payNo(), PaymentStatus.INIT, target);
        if (!updated) {
            // 并发：另一回调已处理 -> 不重复发布事件，返回当前聚合状态（INIT）
            return PaymentAssembler.toDTO(payment);
        }

        if (cmd.success()) {
            payment.markSuccess();
            outboxService.enqueue(Topics.ORDER_PAID, new OrderPaidMessage(
                    UUID.randomUUID().toString(), payment.orderNo(), cmd.payNo(), payment.amount()));
            log.info("Payment {} succeeded for order {}", cmd.payNo(), payment.orderNo());
        } else {
            payment.markFailed();
        }
        return PaymentAssembler.toDTO(payment);
    }
}

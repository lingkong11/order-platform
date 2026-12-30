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
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 支付回调用例：INIT → SUCCESS / FAILED，幂等；成功且 CAS 抢到时通过 outbox 发布 ORDER_PAID 事件。
 */
@Component
@RequiredArgsConstructor
public class PaymentCallbackCmdExe {

    private static final Logger log = LoggerFactory.getLogger(PaymentCallbackCmdExe.class);

    private final PaymentGateway paymentGateway;
    private final OutboxService outboxService;

    @Transactional(rollbackFor = Exception.class)
    public PaymentDTO execute(PaymentCallbackCmd cmd) {
        Payment payment = paymentGateway.findByPayNo(cmd.payNo());
        if (payment == null) {
            throw new BizException(ErrorCode.B_PAYMENT_NOT_FOUND);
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

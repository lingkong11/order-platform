package com.lion.orderplatform.payment.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.payment.app.dto.RefundAssembler;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.app.dto.RefundPaymentCmd;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.gateway.RefundGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import com.lion.orderplatform.payment.domain.payment.Refund;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 退款用例：校验 → 幂等键命中直接返回 → 额度校验 → 原子占用额度（CAS）→ 落退款单（SUCCESS）→ outbox 发布 ORDER_REFUNDED。
 * 同一幂等键的并发请求由 uk(pay_no, idem_key) 裁决：冲突抛 DuplicateKeyException（事务回滚），由 Controller 重查返回首笔退款单。
 */
@Component
@RequiredArgsConstructor
public class RefundPaymentCmdExe {

    private final PaymentGateway paymentGateway;
    private final RefundGateway refundGateway;
    private final OutboxService outboxService;

    @Transactional(rollbackFor = Exception.class)
    public RefundDTO execute(RefundPaymentCmd cmd) {
        if (cmd == null || cmd.payNo() == null || cmd.payNo().isBlank()
                || cmd.amount() == null || cmd.amount() <= 0) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "payNo and positive amount are required");
        }
        String idemKey = normalizeKey(cmd.idempotencyKey());

        Payment payment = paymentGateway.findByPayNo(cmd.payNo());
        if (payment == null) {
            throw new BizException(ErrorCode.B_PAYMENT_NOT_FOUND);
        }
        if (idemKey != null) {
            Refund existing = refundGateway.findByPayNoAndIdemKey(cmd.payNo(), idemKey);
            if (existing != null) {
                return RefundAssembler.toDTO(existing);
            }
        }
        if (payment.status() != PaymentStatus.SUCCESS) {
            throw new BizException(ErrorCode.B_PAYMENT_STATUS_INVALID, "only SUCCESS payment can be refunded");
        }
        if (!payment.canRefund(cmd.amount())) {
            throw new BizException(ErrorCode.B_REFUND_AMOUNT_EXCEEDED);
        }
        // 原子占用额度：并发部分退款时由 DB 条件更新保证累计退款 <= 实付
        if (!paymentGateway.reserveRefund(cmd.payNo(), cmd.amount())) {
            throw new BizException(ErrorCode.B_REFUND_AMOUNT_EXCEEDED);
        }

        String refundNo = SnowflakeIdGenerator.no("R");
        Refund refund = Refund.create(
                SnowflakeIdGenerator.id(),
                refundNo,
                cmd.payNo(),
                payment.orderNo(),
                cmd.amount(),
                cmd.reason(),
                idemKey != null ? idemKey : refundNo,
                LocalDateTime.now());
        refund.markSuccess(); // mock 渠道同步成功（真实渠道应为异步回调再置 SUCCESS）
        refundGateway.save(refund);

        outboxService.enqueue(Topics.ORDER_REFUNDED,
                new OrderRefundedEvent(refund.refundNo(), refund.orderNo(), cmd.payNo(), refund.amount()));
        return RefundAssembler.toDTO(refund);
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > 64) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "Idempotency-Key too long (max 64)");
        }
        return trimmed;
    }
}

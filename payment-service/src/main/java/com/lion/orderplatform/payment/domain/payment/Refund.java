package com.lion.orderplatform.payment.domain.payment;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;

import java.time.LocalDateTime;

/**
 * 退款单聚合：INIT → SUCCESS / FAILED，仅允许从 INIT 迁移一次。
 */
public class Refund {

    private final Long id;
    private final String refundNo;
    private final String payNo;
    private final String orderNo;
    private final long amount;
    private final String reason;
    private final String idemKey;
    private final LocalDateTime createdAt;

    private RefundStatus status;

    public Refund(Long id, String refundNo, String payNo, String orderNo, long amount,
                  String reason, String idemKey, RefundStatus status, LocalDateTime createdAt) {
        this.id = id;
        this.refundNo = refundNo;
        this.payNo = payNo;
        this.orderNo = orderNo;
        this.amount = amount;
        this.reason = reason;
        this.idemKey = idemKey;
        this.status = status;
        this.createdAt = createdAt;
    }

    public static Refund create(Long id, String refundNo, String payNo, String orderNo, long amount,
                                String reason, String idemKey, LocalDateTime createdAt) {
        return new Refund(id, refundNo, payNo, orderNo, amount, reason, idemKey, RefundStatus.INIT, createdAt);
    }

    public void markSuccess() {
        transitionTo(RefundStatus.SUCCESS);
    }

    public void markFailed() {
        transitionTo(RefundStatus.FAILED);
    }

    private void transitionTo(RefundStatus target) {
        if (status != RefundStatus.INIT) {
            throw new BizException(ErrorCode.B_PAYMENT_STATUS_INVALID);
        }
        this.status = target;
    }

    public Long id() {
        return id;
    }

    public String refundNo() {
        return refundNo;
    }

    public String payNo() {
        return payNo;
    }

    public String orderNo() {
        return orderNo;
    }

    public long amount() {
        return amount;
    }

    public String reason() {
        return reason;
    }

    public String idemKey() {
        return idemKey;
    }

    public RefundStatus status() {
        return status;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }
}

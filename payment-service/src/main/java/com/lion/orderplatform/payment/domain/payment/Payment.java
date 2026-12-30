package com.lion.orderplatform.payment.domain.payment;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.PaymentStatus;

import java.time.LocalDateTime;

/**
 * 支付单聚合：只允许 INIT → SUCCESS / FAILED 一次性迁移；金额单位：分。
 */
public class Payment {

    private final Long id;
    private final String payNo;
    private final String orderNo;
    private final long amount;
    private final LocalDateTime createdAt;

    private PaymentStatus status;

    public Payment(Long id, String payNo, String orderNo, long amount, PaymentStatus status, LocalDateTime createdAt) {
        this.id = id;
        this.payNo = payNo;
        this.orderNo = orderNo;
        this.amount = amount;
        this.status = status;
        this.createdAt = createdAt;
    }

    /** 工厂方法：创建一笔 INIT 状态的支付单。 */
    public static Payment create(Long id, String payNo, String orderNo, long amount, LocalDateTime createdAt) {
        return new Payment(id, payNo, orderNo, amount, PaymentStatus.INIT, createdAt);
    }

    public boolean isInit() {
        return status == PaymentStatus.INIT;
    }

    public void markSuccess() {
        transitionTo(PaymentStatus.SUCCESS);
    }

    public void markFailed() {
        transitionTo(PaymentStatus.FAILED);
    }

    private void transitionTo(PaymentStatus target) {
        if (status != PaymentStatus.INIT) {
            throw new BizException(ErrorCode.B_PAYMENT_STATUS_INVALID);
        }
        this.status = target;
    }

    public Long id() {
        return id;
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

    public PaymentStatus status() {
        return status;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }
}

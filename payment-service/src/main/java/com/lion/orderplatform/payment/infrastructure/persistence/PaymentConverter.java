package com.lion.orderplatform.payment.infrastructure.persistence;

import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.payment.domain.payment.Payment;

import java.time.LocalDateTime;

/** 支付单领域对象 ↔ 数据对象。 */
public final class PaymentConverter {

    private PaymentConverter() {
    }

    public static PaymentDO toDO(Payment payment) {
        PaymentDO entity = new PaymentDO();
        entity.setId(payment.id());
        entity.setPayNo(payment.payNo());
        entity.setOrderNo(payment.orderNo());
        entity.setAmount(payment.amount());
        entity.setStatus(payment.status().name());
        entity.setRefundedAmount(payment.refundedAmount());
        entity.setCreatedAt(payment.createdAt());
        entity.setUpdatedAt(LocalDateTime.now());
        return entity;
    }

    public static Payment toDomain(PaymentDO entity) {
        return new Payment(
                entity.getId(),
                entity.getPayNo(),
                entity.getOrderNo(),
                entity.getAmount(),
                PaymentStatus.valueOf(entity.getStatus()),
                entity.getCreatedAt(),
                entity.getRefundedAmount() == null ? 0L : entity.getRefundedAmount());
    }
}

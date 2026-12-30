package com.lion.orderplatform.payment.infrastructure.persistence;

import com.lion.orderplatform.payment.domain.payment.Refund;
import com.lion.orderplatform.payment.domain.payment.RefundStatus;

import java.time.LocalDateTime;

/** 退款单领域对象 ↔ 数据对象。 */
public final class RefundConverter {

    private RefundConverter() {
    }

    public static RefundDO toDO(Refund refund) {
        LocalDateTime now = LocalDateTime.now();
        RefundDO entity = new RefundDO();
        entity.setId(refund.id());
        entity.setRefundNo(refund.refundNo());
        entity.setPayNo(refund.payNo());
        entity.setOrderNo(refund.orderNo());
        entity.setAmount(refund.amount());
        entity.setStatus(refund.status().name());
        entity.setIdemKey(refund.idemKey());
        entity.setReason(refund.reason());
        entity.setCreatedAt(refund.createdAt());
        entity.setUpdatedAt(now);
        return entity;
    }

    public static Refund toDomain(RefundDO entity) {
        return new Refund(
                entity.getId(),
                entity.getRefundNo(),
                entity.getPayNo(),
                entity.getOrderNo(),
                entity.getAmount(),
                entity.getReason(),
                entity.getIdemKey(),
                RefundStatus.valueOf(entity.getStatus()),
                entity.getCreatedAt());
    }
}

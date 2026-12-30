package com.lion.orderplatform.payment.app.dto;

import com.lion.orderplatform.payment.domain.payment.Refund;

import java.util.List;

/** 退款单领域对象 → DTO。 */
public final class RefundAssembler {

    private RefundAssembler() {
    }

    public static RefundDTO toDTO(Refund refund) {
        return new RefundDTO(
                refund.id(),
                refund.refundNo(),
                refund.payNo(),
                refund.orderNo(),
                refund.amount(),
                refund.status().name(),
                refund.reason(),
                refund.createdAt());
    }

    public static List<RefundDTO> toDTOList(List<Refund> refunds) {
        return refunds.stream().map(RefundAssembler::toDTO).toList();
    }
}

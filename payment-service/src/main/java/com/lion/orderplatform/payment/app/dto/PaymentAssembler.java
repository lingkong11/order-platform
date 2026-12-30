package com.lion.orderplatform.payment.app.dto;

import com.lion.orderplatform.payment.domain.payment.Payment;

import java.util.List;

/** 支付单领域对象 → DTO。 */
public final class PaymentAssembler {

    private PaymentAssembler() {
    }

    public static PaymentDTO toDTO(Payment payment) {
        return new PaymentDTO(
                payment.id(),
                payment.payNo(),
                payment.orderNo(),
                payment.amount(),
                payment.status().name(),
                payment.refundedAmount(),
                payment.createdAt());
    }

    public static List<PaymentDTO> toDTOList(List<Payment> payments) {
        return payments.stream().map(PaymentAssembler::toDTO).toList();
    }
}

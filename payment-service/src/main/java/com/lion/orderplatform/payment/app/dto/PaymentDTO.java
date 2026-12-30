package com.lion.orderplatform.payment.app.dto;

import java.time.LocalDateTime;

/** 支付单 DTO（金额单位：分）。 */
public record PaymentDTO(
        Long id,
        String payNo,
        String orderNo,
        Long amount,
        String status,
        Long refundedAmount,
        LocalDateTime createdAt
) {
}

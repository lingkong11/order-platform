package com.lion.orderplatform.payment.app.dto;

import java.time.LocalDateTime;

/** 退款单 DTO（金额单位：分）。 */
public record RefundDTO(
        Long id,
        String refundNo,
        String payNo,
        String orderNo,
        Long amount,
        String status,
        String reason,
        LocalDateTime createdAt
) {
}

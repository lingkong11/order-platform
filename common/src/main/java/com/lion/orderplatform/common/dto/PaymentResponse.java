package com.lion.orderplatform.common.dto;

import java.time.LocalDateTime;

/** 支付单响应体。 */
public record PaymentResponse(
        Long id,
        String payNo,
        String orderNo,
        Long amount,
        String status,
        LocalDateTime createdAt
) {
}

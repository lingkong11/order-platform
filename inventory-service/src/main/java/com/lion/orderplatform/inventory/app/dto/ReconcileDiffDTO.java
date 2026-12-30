package com.lion.orderplatform.inventory.app.dto;

import java.time.LocalDateTime;

/** 对账差异 DTO。 */
public record ReconcileDiffDTO(
        Long id,
        String bizType,
        String bizId,
        Long expected,
        Long actual,
        Long diff,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

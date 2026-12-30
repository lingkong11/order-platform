package com.lion.orderplatform.order.app.dto;

import com.lion.orderplatform.order.domain.order.OrderStatusLog;

import java.util.List;

/** 状态流水领域对象 → DTO。 */
public final class OrderStatusLogAssembler {

    private OrderStatusLogAssembler() {
    }

    public static OrderStatusLogDTO toDTO(OrderStatusLog log) {
        return new OrderStatusLogDTO(
                log.id(),
                log.orderNo(),
                log.fromStatus() == null ? null : log.fromStatus().name(),
                log.toStatus().name(),
                log.reason().name(),
                log.createdAt());
    }

    public static List<OrderStatusLogDTO> toDTOList(List<OrderStatusLog> logs) {
        return logs.stream().map(OrderStatusLogAssembler::toDTO).toList();
    }
}

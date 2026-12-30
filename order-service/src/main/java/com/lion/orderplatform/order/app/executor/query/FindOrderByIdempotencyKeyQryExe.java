package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.order.app.dto.OrderAssembler;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.domain.gateway.IdempotencyGateway;
import com.lion.orderplatform.order.domain.gateway.IdempotencyRecord;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.order.Order;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 按 Idempotency-Key 查询已创建订单（幂等冲突后重查用）。 */
@Component
@RequiredArgsConstructor
public class FindOrderByIdempotencyKeyQryExe {

    private final IdempotencyGateway idempotencyGateway;
    private final OrderGateway orderGateway;

    public OrderDTO execute(String idempotencyKey) {
        IdempotencyRecord record = idempotencyGateway.find(idempotencyKey);
        if (record == null || record.orderNo() == null) {
            return null;
        }
        Order order = orderGateway.findByOrderNo(record.orderNo());
        return order == null ? null : OrderAssembler.toDTO(order);
    }
}

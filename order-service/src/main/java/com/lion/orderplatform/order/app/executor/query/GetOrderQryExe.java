package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.order.app.dto.GetOrderQry;
import com.lion.orderplatform.order.app.dto.OrderAssembler;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.order.Order;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 查询订单详情。 */
@Component
@RequiredArgsConstructor
public class GetOrderQryExe {

    private final OrderGateway orderGateway;

    public OrderDTO execute(GetOrderQry qry) {
        Order order = orderGateway.findByOrderNo(qry.orderNo());
        if (order == null) {
            throw new BizException(ErrorCode.B_ORDER_NOT_FOUND);
        }
        return OrderAssembler.toDTO(order);
    }
}

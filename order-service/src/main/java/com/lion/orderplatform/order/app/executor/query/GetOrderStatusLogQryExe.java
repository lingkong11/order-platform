package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.order.app.dto.OrderStatusLogAssembler;
import com.lion.orderplatform.order.app.dto.OrderStatusLogDTO;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.OrderStatusLogGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** 查询订单状态流水：订单不存在抛 B_ORDER_NOT_FOUND，存在则按时间正序返回。 */
@Component
@RequiredArgsConstructor
public class GetOrderStatusLogQryExe {

    private final OrderGateway orderGateway;
    private final OrderStatusLogGateway orderStatusLogGateway;

    public List<OrderStatusLogDTO> execute(String orderNo) {
        if (orderGateway.findByOrderNo(orderNo) == null) {
            throw new BizException(ErrorCode.B_ORDER_NOT_FOUND);
        }
        return OrderStatusLogAssembler.toDTOList(orderStatusLogGateway.findByOrderNo(orderNo));
    }
}

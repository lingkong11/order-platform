package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.order.app.dto.ListOrdersQry;
import com.lion.orderplatform.order.app.dto.OrderAssembler;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** 按用户分页查询订单（创建时间倒序，单页最多 100 条）。 */
@Component
@RequiredArgsConstructor
public class ListOrdersQryExe {

    private static final int MAX_PAGE_SIZE = 100;

    private final OrderGateway orderGateway;

    public List<OrderDTO> execute(ListOrdersQry qry) {
        if (qry.userId() == null) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "userId is required");
        }
        int page = Math.max(qry.page(), 1);
        int size = Math.min(Math.max(qry.size(), 1), MAX_PAGE_SIZE);
        return OrderAssembler.toDTOList(orderGateway.listByUser(qry.userId(), page, size));
    }
}

package com.lion.orderplatform.order.app.impl;

import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.order.app.OrderServiceI;
import com.lion.orderplatform.order.app.dto.CancelOrderCmd;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.GetOrderQry;
import com.lion.orderplatform.order.app.dto.ListOrdersQry;
import com.lion.orderplatform.order.app.dto.OrderCursorPage;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.app.dto.OrderStatusLogDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewQry;
import com.lion.orderplatform.order.app.executor.command.CancelOrderCmdExe;
import com.lion.orderplatform.order.app.executor.command.CreateOrderCmdExe;
import com.lion.orderplatform.order.app.executor.command.HandleOrderPaidCmdExe;
import com.lion.orderplatform.order.app.executor.command.HandleOrderRefundedCmdExe;
import com.lion.orderplatform.order.app.executor.command.HandleOrderTimeoutCmdExe;
import com.lion.orderplatform.order.app.executor.query.FindOrderByIdempotencyKeyQryExe;
import com.lion.orderplatform.order.app.executor.query.GetOrderQryExe;
import com.lion.orderplatform.order.app.executor.query.GetOrderStatusLogQryExe;
import com.lion.orderplatform.order.app.executor.query.ListOrdersCursorQryExe;
import com.lion.orderplatform.order.app.executor.query.ListOrdersQryExe;
import com.lion.orderplatform.order.app.executor.query.PricePreviewQryExe;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 应用服务薄壳：只做用例转发，不写业务逻辑。
 */
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderServiceI {

    private final CreateOrderCmdExe createOrderCmdExe;
    private final CancelOrderCmdExe cancelOrderCmdExe;
    private final HandleOrderTimeoutCmdExe handleOrderTimeoutCmdExe;
    private final HandleOrderPaidCmdExe handleOrderPaidCmdExe;
    private final HandleOrderRefundedCmdExe handleOrderRefundedCmdExe;
    private final GetOrderStatusLogQryExe getOrderStatusLogQryExe;
    private final GetOrderQryExe getOrderQryExe;
    private final ListOrdersQryExe listOrdersQryExe;
    private final ListOrdersCursorQryExe listOrdersCursorQryExe;
    private final PricePreviewQryExe pricePreviewQryExe;
    private final FindOrderByIdempotencyKeyQryExe findOrderByIdempotencyKeyQryExe;

    @Override
    public OrderDTO createOrder(CreateOrderCmd cmd) {
        return createOrderCmdExe.execute(cmd);
    }

    @Override
    public OrderDTO getByOrderNo(String orderNo) {
        return getOrderQryExe.execute(new GetOrderQry(orderNo));
    }

    @Override
    public OrderDTO findByIdempotentKey(String idempotencyKey) {
        return findOrderByIdempotencyKeyQryExe.execute(idempotencyKey);
    }

    @Override
    public OrderDTO cancel(String orderNo) {
        return cancelOrderCmdExe.execute(new CancelOrderCmd(orderNo));
    }

    @Override
    public List<OrderDTO> listByUser(Long userId, int page, int size) {
        return listOrdersQryExe.execute(new ListOrdersQry(userId, page, size));
    }

    @Override
    public OrderCursorPage listByUserCursor(Long userId, String cursor, int size) {
        return listOrdersCursorQryExe.execute(new com.lion.orderplatform.order.app.dto.ListOrdersCursorQry(userId, cursor, size));
    }

    @Override
    public PricePreviewDTO previewPrice(PricePreviewQry qry) {
        return pricePreviewQryExe.execute(qry);
    }

    @Override
    public List<OrderStatusLogDTO> listStatusLogs(String orderNo) {
        return getOrderStatusLogQryExe.execute(orderNo);
    }

    @Override
    public void handleRefunded(OrderRefundedEvent event) {
        handleOrderRefundedCmdExe.execute(event);
    }

    @Override
    public void handleTimeout(String orderNo) {
        handleOrderTimeoutCmdExe.execute(orderNo);
    }

    @Override
    public void handlePaid(OrderPaidMessage message) {
        handleOrderPaidCmdExe.execute(message);
    }
}
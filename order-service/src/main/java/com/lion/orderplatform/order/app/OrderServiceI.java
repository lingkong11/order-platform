package com.lion.orderplatform.order.app;

import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderCursorPage;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.app.dto.OrderStatusLogDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewQry;

import java.util.List;

/**
 * 订单应用服务接口（入站适配层与 Executor 之间的门面）。
 */
public interface OrderServiceI {

    OrderDTO createOrder(CreateOrderCmd cmd);

    OrderDTO getByOrderNo(String orderNo);

    OrderDTO findByIdempotentKey(String idempotencyKey);

    OrderDTO cancel(String orderNo);

    List<OrderDTO> listByUser(Long userId, int page, int size);

    /** 用户订单游标分页（seek，按 created_at/id 倒序，深分页稳定）。 */
    OrderCursorPage listByUserCursor(Long userId, String cursor, int size);

    /** 价格试算（不产生写操作）。 */
    PricePreviewDTO previewPrice(PricePreviewQry qry);

    /** 查询订单的状态流水（按时间正序）。 */
    List<OrderStatusLogDTO> listStatusLogs(String orderNo);

    /** 退款成功处理（消费 ORDER_REFUNDED）：累计已退金额，全额退款 → REFUNDED 并回补库存。 */
    void handleRefunded(OrderRefundedEvent event);

    /** 超时检查（延迟消息 / 定时任务兜底）：PENDING_PAYMENT 且已过期 -> 取消并释放库存。 */
    void handleTimeout(String orderNo);

    /** 支付成功事件：PENDING_PAYMENT -> PAID，确认库存扣减并写 outbox。 */
    void handlePaid(OrderPaidMessage message);
}
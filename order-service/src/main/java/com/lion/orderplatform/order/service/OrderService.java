package com.lion.orderplatform.order.service;

import com.lion.orderplatform.common.dto.CreateOrderRequest;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.OrderResponse;

import java.util.List;

public interface OrderService {

    OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey);

    OrderResponse getByOrderNo(String orderNo);

    OrderResponse findByIdempotentKey(String idempotencyKey);

    OrderResponse cancel(String orderNo);

    List<OrderResponse> listByUser(Long userId, int page, int size);

    /** 超时检查（延迟消息 / 定时任务兜底）：PENDING_PAYMENT 且已过期 -> 取消并释放库存。 */
    void handleTimeout(String orderNo);

    /** 支付成功事件：PENDING_PAYMENT -> PAID，确认库存扣减并写 outbox。 */
    void handlePaid(OrderPaidMessage message);
}

package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.dto.OrderCancelledEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import com.lion.orderplatform.order.domain.gateway.ProcessedMessageGateway;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 超时关单用例（延迟消息 / 定时扫描共用，幂等）：
 * 仅 PENDING_PAYMENT → CANCELLED；释放预扣库存；写 Outbox。
 */
@Component
@RequiredArgsConstructor
public class HandleOrderTimeoutCmdExe {

    private static final Logger log = LoggerFactory.getLogger(HandleOrderTimeoutCmdExe.class);

    private final OrderGateway orderGateway;
    private final InventoryGateway inventoryGateway;
    private final ProcessedMessageGateway processedMessageGateway;
    private final OutboxService outboxService;
    private final UserCouponGateway userCouponGateway;

    @Transactional(rollbackFor = Exception.class)
    public void execute(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            return;
        }
        String consumedId = "timeout:" + orderNo;
        if (processedMessageGateway.isProcessed(consumedId)) {
            return;
        }

        Order order = orderGateway.findByOrderNo(orderNo);
        if (order == null || order.status() != OrderStatus.PENDING_PAYMENT) {
            // 订单不存在 / 已支付 / 已取消 -> 无需处理，记已消费
            processedMessageGateway.markProcessed(consumedId, Topics.ORDER_TIMEOUT_CHECK);
            return;
        }

        boolean updated = orderGateway.updateStatus(orderNo, OrderStatus.PENDING_PAYMENT,
                OrderStatus.CANCELLED, StatusChangeReason.TIMEOUT);
        if (updated) {
            // 释放库存；失败则抛异常回滚事务，由 MQ 重试
            inventoryGateway.release(orderNo);
            userCouponGateway.releaseByOrderNo(orderNo); // 退券（幂等）
            outboxService.enqueue(Topics.ORDER_CANCELLED, new OrderCancelledEvent(orderNo, "TIMEOUT"));
            log.info("Order {} closed by timeout, stock released", orderNo);
        }
        processedMessageGateway.markProcessed(consumedId, Topics.ORDER_TIMEOUT_CHECK);
    }
}

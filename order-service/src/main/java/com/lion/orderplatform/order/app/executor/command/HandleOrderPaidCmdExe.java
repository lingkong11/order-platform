package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderPaidConfirmedEvent;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.ProcessedMessageGateway;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 支付成功处理用例（消费 ORDER_PAID 事件）：
 * PENDING_PAYMENT → PAID（CAS）→ 确认库存 → 写 Outbox（ORDER_PAID_CONFIRMED）→ 记已消费。
 */
@Component
@RequiredArgsConstructor
public class HandleOrderPaidCmdExe {

    private static final Logger log = LoggerFactory.getLogger(HandleOrderPaidCmdExe.class);

    private final OrderGateway orderGateway;
    private final InventoryGateway inventoryGateway;
    private final ProcessedMessageGateway processedMessageGateway;
    private final OutboxService outboxService;

    @Transactional(rollbackFor = Exception.class)
    public void execute(OrderPaidMessage message) {
        if (message == null || message.orderNo() == null) {
            return;
        }
        String consumedId = message.messageId() != null
                ? message.messageId()
                : "paid:" + message.payNo();
        if (processedMessageGateway.isProcessed(consumedId)) {
            return;
        }

        Order order = orderGateway.findByOrderNo(message.orderNo());
        if (order == null) {
            // 抛异常让 MQ 重试
            throw new BizException(ErrorCode.B_ORDER_NOT_FOUND);
        }

        if (message.amount() == null || message.amount().longValue() != order.totalAmount().cents()) {
            // 金额不符：属于不可重试的数据错误，记录日志并确认消费（不置为已支付）
            log.error("ORDER_PAID amount mismatch for order {}: expected {}, got {} (payNo={})",
                    message.orderNo(), order.totalAmount().cents(), message.amount(), message.payNo());
            processedMessageGateway.markProcessed(consumedId, Topics.ORDER_PAID);
            return;
        }

        if (order.status() == OrderStatus.PENDING_PAYMENT) {
            order.markPaid();
            boolean updated = orderGateway.updateStatus(message.orderNo(),
                    OrderStatus.PENDING_PAYMENT, OrderStatus.PAID, StatusChangeReason.PAYMENT);
            if (updated) {
                inventoryGateway.confirm(message.orderNo());
                outboxService.enqueue(Topics.ORDER_PAID_CONFIRMED,
                        new OrderPaidConfirmedEvent(message.orderNo(), message.payNo()));
                log.info("Order {} marked PAID (payNo={})", message.orderNo(), message.payNo());
            }
        }
        processedMessageGateway.markProcessed(consumedId, Topics.ORDER_PAID);
    }
}

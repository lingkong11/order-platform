package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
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
 * 退款成功处理用例（消费 ORDER_REFUNDED 事件）：
 * 累计已退金额（条件更新，防超退）→ 累计等于应付时 CAS PAID → REFUNDED（reason=REFUND）并回补库存；部分退款保持 PAID。
 */
@Component
@RequiredArgsConstructor
public class HandleOrderRefundedCmdExe {

    private static final Logger log = LoggerFactory.getLogger(HandleOrderRefundedCmdExe.class);

    private final OrderGateway orderGateway;
    private final InventoryGateway inventoryGateway;
    private final ProcessedMessageGateway processedMessageGateway;

    @Transactional(rollbackFor = Exception.class)
    public void execute(OrderRefundedEvent message) {
        if (message == null || message.orderNo() == null || message.refundNo() == null || message.amount() <= 0) {
            return;
        }
        String consumedId = "refund:" + message.refundNo();
        if (processedMessageGateway.isProcessed(consumedId)) {
            return;
        }

        Order order = orderGateway.findByOrderNo(message.orderNo());
        if (order == null) {
            // 让 MQ 重试
            throw new BizException(ErrorCode.B_ORDER_NOT_FOUND);
        }
        if (order.status() != OrderStatus.PAID) {
            log.error("Refund {} for order {} in status {} ignored", message.refundNo(), message.orderNo(), order.status());
            processedMessageGateway.markProcessed(consumedId, Topics.ORDER_REFUNDED);
            return;
        }

        if (order.refundedAmount() + message.amount() > order.totalAmount().cents()) {
            // 事件金额超过剩余可退金额：数据不一致，重试无意义 -> 记录并确认消费
            log.error("Refund {} exceeds refundable amount of order {}: amount={}, refunded={}, total={}",
                    message.refundNo(), message.orderNo(), message.amount(), order.refundedAmount(), order.totalAmount().cents());
            processedMessageGateway.markProcessed(consumedId, Topics.ORDER_REFUNDED);
            return;
        }
        order.applyRefund(message.amount()); // 校验状态与累计上限；全额时聚合内部迁移为 REFUNDED
        if (!orderGateway.addRefundedAmount(message.orderNo(), message.amount())) {
            // 条件更新落空：订单状态已变或累计将超出应付金额（不可重试的数据问题）-> 记录并确认消费
            log.error("Refund {} cannot be applied to order {}: status/amount guard rejected amount={}",
                    message.refundNo(), message.orderNo(), message.amount());
            processedMessageGateway.markProcessed(consumedId, Topics.ORDER_REFUNDED);
            return;
        }
        if (order.status() == OrderStatus.REFUNDED) {
            boolean updated = orderGateway.updateStatus(message.orderNo(),
                    OrderStatus.PAID, OrderStatus.REFUNDED, StatusChangeReason.REFUND);
            if (updated) {
                inventoryGateway.restock(message.orderNo());
                log.info("Order {} fully refunded by {}, stock restocked", message.orderNo(), message.refundNo());
            }
        }
        processedMessageGateway.markProcessed(consumedId, Topics.ORDER_REFUNDED);
    }
}

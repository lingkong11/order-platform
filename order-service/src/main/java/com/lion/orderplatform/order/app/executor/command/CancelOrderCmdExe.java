package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderCancelledEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.CancelOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderAssembler;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 取消订单用例：状态机校验（聚合方法）→ CAS 推进到 CANCELLED → 释放预扣库存 → 写 Outbox。
 */
@Component
@RequiredArgsConstructor
public class CancelOrderCmdExe {

    private final OrderGateway orderGateway;
    private final InventoryGateway inventoryGateway;
    private final OutboxService outboxService;
    private final UserCouponGateway userCouponGateway;

    @Transactional(rollbackFor = Exception.class)
    public OrderDTO execute(CancelOrderCmd cmd) {
        String orderNo = cmd.orderNo();
        Order order = orderGateway.findByOrderNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.B_ORDER_NOT_FOUND);
        }
        OrderStatus from = order.status();
        // 非法迁移（如已支付）在聚合内部被拒
        order.cancel();

        boolean updated = orderGateway.updateStatus(orderNo, from, OrderStatus.CANCELLED,
                StatusChangeReason.USER_CANCEL);
        if (!updated) {
            throw new BizException(ErrorCode.B_ORDER_STATUS_INVALID);
        }

        inventoryGateway.release(orderNo);
        userCouponGateway.releaseByOrderNo(orderNo); // 退券（幂等）
        outboxService.enqueue(Topics.ORDER_CANCELLED, new OrderCancelledEvent(orderNo, "USER_CANCEL"));

        Order reloaded = orderGateway.findByOrderNo(orderNo);
        return OrderAssembler.toDTO(reloaded != null ? reloaded : order);
    }
}

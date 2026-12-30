package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.dto.OrderCancelledEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import com.lion.orderplatform.order.domain.gateway.ProcessedMessageGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import com.lion.orderplatform.order.domain.order.OrderItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HandleOrderTimeoutCmdExeTest {

    private static final String CONSUMED_ID = "timeout:O1";

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private UserCouponGateway userCouponGateway;
    @Mock
    private InventoryGateway inventoryGateway;
    @Mock
    private ProcessedMessageGateway processedMessageGateway;
    @Mock
    private OutboxService outboxService;

    private HandleOrderTimeoutCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new HandleOrderTimeoutCmdExe(orderGateway, inventoryGateway, processedMessageGateway, outboxService, userCouponGateway);
    }

    private static Order order(String orderNo, OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, orderNo, 1001L, Money.of(1199800L), status, now.minusMinutes(1), now.minusMinutes(31),
                List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)));
    }

    @Test
    @DisplayName("handleTimeout: PENDING_PAYMENT 已过期 -> 取消 + 释放库存 + 写 outbox + 记已消费")
    void handleTimeout_cancelsPendingPayment() {
        when(processedMessageGateway.isProcessed(CONSUMED_ID)).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT));
        when(orderGateway.updateStatus("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED,
                StatusChangeReason.TIMEOUT))
                .thenReturn(true);

        exe.execute("O1");

        verify(inventoryGateway).release("O1");
        verify(userCouponGateway).releaseByOrderNo("O1");
        verify(outboxService).enqueue(eq(Topics.ORDER_CANCELLED), any(OrderCancelledEvent.class));
        verify(processedMessageGateway).markProcessed(CONSUMED_ID, Topics.ORDER_TIMEOUT_CHECK);
    }

    @Test
    @DisplayName("handleTimeout: 已支付订单 -> 忽略，不释放库存")
    void handleTimeout_ignoresPaidOrder() {
        when(processedMessageGateway.isProcessed(CONSUMED_ID)).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PAID));

        exe.execute("O1");

        verify(inventoryGateway, never()).release(anyString());
        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(processedMessageGateway).markProcessed(CONSUMED_ID, Topics.ORDER_TIMEOUT_CHECK);
    }

    @Test
    @DisplayName("handleTimeout: 消息已消费过 -> 直接返回（消费幂等）")
    void handleTimeout_idempotentOnDuplicateDelivery() {
        when(processedMessageGateway.isProcessed(CONSUMED_ID)).thenReturn(true);

        exe.execute("O1");

        verify(orderGateway, never()).findByOrderNo(anyString());
        verify(inventoryGateway, never()).release(anyString());
        verify(processedMessageGateway, never()).markProcessed(anyString(), anyString());
    }

    @Test
    @DisplayName("handleTimeout: 订单不存在 -> 记录已消费并返回")
    void handleTimeout_orderMissing() {
        when(processedMessageGateway.isProcessed(CONSUMED_ID)).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(null);

        exe.execute("O1");

        verify(inventoryGateway, never()).release(anyString());
        verify(processedMessageGateway).markProcessed(CONSUMED_ID, Topics.ORDER_TIMEOUT_CHECK);
    }

    @Test
    @DisplayName("handleTimeout: CAS 落空（已被其他线程处理）-> 不释放库存，仍记已消费")
    void handleTimeout_casMiss() {
        when(processedMessageGateway.isProcessed(CONSUMED_ID)).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT));
        when(orderGateway.updateStatus(anyString(), any(), any(), any())).thenReturn(false);

        exe.execute("O1");

        verify(inventoryGateway, never()).release(anyString());
        verify(processedMessageGateway).markProcessed(CONSUMED_ID, Topics.ORDER_TIMEOUT_CHECK);
    }

    @Test
    @DisplayName("handleTimeout: 空订单号 -> 直接忽略")
    void handleTimeout_blankOrderNo() {
        exe.execute("  ");

        verify(processedMessageGateway, never()).isProcessed(anyString());
    }
}

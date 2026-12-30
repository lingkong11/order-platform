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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HandleOrderPaidCmdExeTest {

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private InventoryGateway inventoryGateway;
    @Mock
    private ProcessedMessageGateway processedMessageGateway;
    @Mock
    private OutboxService outboxService;

    private HandleOrderPaidCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new HandleOrderPaidCmdExe(orderGateway, inventoryGateway, processedMessageGateway, outboxService);
    }

    private static Order order(String orderNo, OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, orderNo, 1001L, Money.of(1199800L), status, now.plusMinutes(30), now,
                List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)));
    }

    @Test
    @DisplayName("handlePaid: PENDING_PAYMENT -> PAID，确认库存并写 outbox")
    void handlePaid_confirmsStockAndMarksPaid() {
        when(processedMessageGateway.isProcessed("m1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT));
        when(orderGateway.updateStatus("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                StatusChangeReason.PAYMENT))
                .thenReturn(true);

        exe.execute(new OrderPaidMessage("m1", "O1", "P1", 1199800L));

        verify(inventoryGateway).confirm("O1");
        verify(outboxService).enqueue(eq(Topics.ORDER_PAID_CONFIRMED), any(OrderPaidConfirmedEvent.class));
        verify(processedMessageGateway).markProcessed("m1", Topics.ORDER_PAID);
    }

    @Test
    @DisplayName("handlePaid: 重复消息 -> 直接返回（消费幂等）")
    void handlePaid_idempotentOnDuplicateMessage() {
        when(processedMessageGateway.isProcessed("m1")).thenReturn(true);

        exe.execute(new OrderPaidMessage("m1", "O1", "P1", 1199800L));

        verify(orderGateway, never()).findByOrderNo(anyString());
        verify(inventoryGateway, never()).confirm(anyString());
        verify(processedMessageGateway, never()).markProcessed(anyString(), anyString());
    }

    @Test
    @DisplayName("handlePaid: 订单已是 PAID -> 不重复确认库存")
    void handlePaid_alreadyPaid() {
        when(processedMessageGateway.isProcessed("m1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PAID));

        exe.execute(new OrderPaidMessage("m1", "O1", "P1", 1199800L));

        verify(inventoryGateway, never()).confirm(anyString());
        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(processedMessageGateway).markProcessed("m1", Topics.ORDER_PAID);
    }

    @Test
    @DisplayName("handlePaid: 订单不存在 -> 抛出异常让 MQ 重试（不记已消费）")
    void handlePaid_orderNotFoundThrows() {
        when(processedMessageGateway.isProcessed("m1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new OrderPaidMessage("m1", "O1", "P1", 100L)));

        assertEquals(ErrorCode.B_ORDER_NOT_FOUND.getCode(), ex.getCode());
        verify(processedMessageGateway, never()).markProcessed(anyString(), anyString());
    }

    @Test
    @DisplayName("handlePaid: 消息缺少 messageId 时用 payNo 兜底去重")
    void handlePaid_fallsBackToPayNoAsMessageId() {
        when(processedMessageGateway.isProcessed("paid:P1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.CANCELLED));

        exe.execute(new OrderPaidMessage(null, "O1", "P1", 1199800L));

        verify(processedMessageGateway).markProcessed("paid:P1", Topics.ORDER_PAID);
        verify(inventoryGateway, never()).confirm(anyString());
    }

    @Test
    @DisplayName("handlePaid: 事件金额与订单应付金额不符 -> 不置为已支付，记录日志并确认消费")
    void handlePaid_amountMismatchRejected() {
        when(processedMessageGateway.isProcessed("m1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT));

        exe.execute(new OrderPaidMessage("m1", "O1", "P1", 1L));

        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(inventoryGateway, never()).confirm(anyString());
        verify(outboxService, never()).enqueue(anyString(), any());
        verify(processedMessageGateway).markProcessed("m1", Topics.ORDER_PAID);
    }
}

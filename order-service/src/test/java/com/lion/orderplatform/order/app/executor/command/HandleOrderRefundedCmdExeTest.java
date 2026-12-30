package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.ProcessedMessageGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HandleOrderRefundedCmdExeTest {

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private InventoryGateway inventoryGateway;
    @Mock
    private ProcessedMessageGateway processedMessageGateway;

    private HandleOrderRefundedCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new HandleOrderRefundedCmdExe(orderGateway, inventoryGateway, processedMessageGateway);
    }

    private static Order order(OrderStatus status, long total, long refunded) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, "O1", 1001L, Money.of(total), status, now.plusMinutes(30), now, List.of(), refunded);
    }

    @Test
    @DisplayName("refund: 全额退款 -> 累计已退=应付，CAS PAID→REFUNDED，回补库存")
    void refund_full_transitionsToRefunded() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order(OrderStatus.PAID, 1000L, 0L));
        when(orderGateway.addRefundedAmount("O1", 1000L)).thenReturn(true);
        when(orderGateway.updateStatus("O1", OrderStatus.PAID, OrderStatus.REFUNDED, StatusChangeReason.REFUND))
                .thenReturn(true);

        exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 1000L));

        verify(orderGateway).addRefundedAmount("O1", 1000L);
        verify(orderGateway).updateStatus("O1", OrderStatus.PAID, OrderStatus.REFUNDED, StatusChangeReason.REFUND);
        verify(inventoryGateway).restock("O1");
        verify(processedMessageGateway).markProcessed("refund:R1", Topics.ORDER_REFUNDED);
    }

    @Test
    @DisplayName("refund: 部分退款 -> 订单保持 PAID，不回补库存")
    void refund_partial_keepsPaid() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order(OrderStatus.PAID, 1000L, 500L));
        when(orderGateway.addRefundedAmount("O1", 300L)).thenReturn(true);

        exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 300L));

        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(inventoryGateway, never()).restock(anyString());
        verify(processedMessageGateway).markProcessed("refund:R1", Topics.ORDER_REFUNDED);
    }

    @Test
    @DisplayName("refund: 重复事件 -> 幂等返回，不重复累计")
    void refund_duplicateMessage() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(true);

        exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 1000L));

        verify(orderGateway, never()).findByOrderNo(anyString());
        verify(orderGateway, never()).addRefundedAmount(anyString(), anyLong());
    }

    @Test
    @DisplayName("refund: 订单不存在 -> 抛 B_ORDER_NOT_FOUND 让 MQ 重试")
    void refund_orderNotFound() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 1000L)));

        assertEquals(ErrorCode.B_ORDER_NOT_FOUND.getCode(), ex.getCode());
        verify(processedMessageGateway, never()).markProcessed(anyString(), anyString());
    }

    @Test
    @DisplayName("refund: 订单非 PAID（如已取消）-> 不累计，记录并确认消费")
    void refund_nonPaidIgnored() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order(OrderStatus.CANCELLED, 1000L, 0L));

        exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 1000L));

        verify(orderGateway, never()).addRefundedAmount(anyString(), anyLong());
        verify(inventoryGateway, never()).restock(anyString());
        verify(processedMessageGateway).markProcessed("refund:R1", Topics.ORDER_REFUNDED);
    }

    @Test
    @DisplayName("refund: 金额超过剩余可退金额 -> 不迁移，记录并确认消费")
    void refund_exceedsRemainingIgnored() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order(OrderStatus.PAID, 1000L, 800L));

        exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 300L));

        verify(orderGateway, never()).addRefundedAmount(anyString(), anyLong());
        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(processedMessageGateway).markProcessed("refund:R1", Topics.ORDER_REFUNDED);
    }

    @Test
    @DisplayName("refund: 条件累计落空（并发/状态已变）-> 不迁移、不回补，确认消费")
    void refund_accumulateCasLost() {
        when(processedMessageGateway.isProcessed("refund:R1")).thenReturn(false);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order(OrderStatus.PAID, 1000L, 0L));
        when(orderGateway.addRefundedAmount("O1", 1000L)).thenReturn(false);

        exe.execute(new OrderRefundedEvent("R1", "O1", "P1", 1000L));

        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(inventoryGateway, never()).restock(anyString());
        verify(processedMessageGateway).markProcessed("refund:R1", Topics.ORDER_REFUNDED);
    }
}

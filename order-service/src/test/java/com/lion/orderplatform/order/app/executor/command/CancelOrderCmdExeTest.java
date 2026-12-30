package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderCancelledEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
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
class CancelOrderCmdExeTest {

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private UserCouponGateway userCouponGateway;
    @Mock
    private InventoryGateway inventoryGateway;
    @Mock
    private OutboxService outboxService;

    private CancelOrderCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new CancelOrderCmdExe(orderGateway, inventoryGateway, outboxService, userCouponGateway);
    }

    private static Order order(String orderNo, OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, orderNo, 1001L, Money.of(1199800L), status, now.plusMinutes(30), now,
                List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)));
    }

    @Test
    @DisplayName("cancel: PENDING_PAYMENT 可取消 -> 释放库存 + 写 outbox")
    void cancel_releasesStockAndWritesOutbox() {
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT));
        when(orderGateway.updateStatus("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED,
                StatusChangeReason.USER_CANCEL))
                .thenReturn(true);

        OrderDTO dto = exe.execute(new com.lion.orderplatform.order.app.dto.CancelOrderCmd("O1"));

        assertEquals(OrderStatus.CANCELLED.name(), dto.status());
        verify(inventoryGateway).release("O1");
        verify(userCouponGateway).releaseByOrderNo("O1");
        verify(outboxService).enqueue(eq(Topics.ORDER_CANCELLED), any(OrderCancelledEvent.class));
    }

    @Test
    @DisplayName("cancel: 已支付订单不可取消")
    void cancel_paidOrderRejected() {
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PAID));

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new com.lion.orderplatform.order.app.dto.CancelOrderCmd("O1")));

        assertEquals(ErrorCode.B_ORDER_STATUS_INVALID.getCode(), ex.getCode());
        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(inventoryGateway, never()).release(anyString());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("cancel: 订单不存在 -> B_ORDER_NOT_FOUND")
    void cancel_orderNotFound() {
        when(orderGateway.findByOrderNo("O404")).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new com.lion.orderplatform.order.app.dto.CancelOrderCmd("O404")));

        assertEquals(ErrorCode.B_ORDER_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("cancel: CAS 落空（并发已变更）-> B_ORDER_STATUS_INVALID，不释放库存")
    void cancel_casMiss() {
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT));
        when(orderGateway.updateStatus(anyString(), any(), any(), any())).thenReturn(false);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new com.lion.orderplatform.order.app.dto.CancelOrderCmd("O1")));

        assertEquals(ErrorCode.B_ORDER_STATUS_INVALID.getCode(), ex.getCode());
        verify(inventoryGateway, never()).release(anyString());
    }

    @Test
    @DisplayName("cancel: 已支付订单不可取消 -> 不退券不释放库存")
    void cancel_paidRejected_noCouponRelease() {
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1", OrderStatus.PAID));

        assertThrows(BizException.class, () -> exe.execute(new com.lion.orderplatform.order.app.dto.CancelOrderCmd("O1")));

        verify(userCouponGateway, never()).releaseByOrderNo(anyString());
        verify(inventoryGateway, never()).release(anyString());
    }
}

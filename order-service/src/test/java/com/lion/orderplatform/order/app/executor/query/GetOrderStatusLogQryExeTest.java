package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.app.dto.OrderStatusLogDTO;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.OrderStatusLogGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;
import com.lion.orderplatform.order.domain.order.OrderStatusLog;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetOrderStatusLogQryExeTest {

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private OrderStatusLogGateway orderStatusLogGateway;

    private GetOrderStatusLogQryExe exe;

    @BeforeEach
    void setUp() {
        exe = new GetOrderStatusLogQryExe(orderGateway, orderStatusLogGateway);
    }

    private static Order order(String orderNo) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, orderNo, 1001L, Money.of(1199800L), OrderStatus.PAID, now.plusMinutes(30), now,
                List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)));
    }

    @Test
    @DisplayName("订单存在 -> 按时间正序返回流水 DTO")
    void logs_mappedInOrder() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 30, 10, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 12, 30, 10, 5);
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1"));
        when(orderStatusLogGateway.findByOrderNo("O1")).thenReturn(List.of(
                new OrderStatusLog(1L, "O1", OrderStatus.CREATED, OrderStatus.PENDING_PAYMENT, StatusChangeReason.CREATE, t1),
                new OrderStatusLog(2L, "O1", OrderStatus.PENDING_PAYMENT, OrderStatus.PAID, StatusChangeReason.PAYMENT, t2)));

        List<OrderStatusLogDTO> logs = exe.execute("O1");

        assertEquals(2, logs.size());
        assertEquals("CREATED", logs.get(0).fromStatus());
        assertEquals("PENDING_PAYMENT", logs.get(0).toStatus());
        assertEquals("CREATE", logs.get(0).reason());
        assertEquals("PAID", logs.get(1).toStatus());
        assertEquals("PAYMENT", logs.get(1).reason());
        assertEquals(t1, logs.get(0).createdAt());
    }

    @Test
    @DisplayName("首次创建（fromStatus 为 null）也能转换")
    void logs_nullFromStatus() {
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1"));
        when(orderStatusLogGateway.findByOrderNo("O1")).thenReturn(List.of(
                new OrderStatusLog(1L, "O1", null, OrderStatus.CREATED, StatusChangeReason.CREATE, LocalDateTime.now())));

        List<OrderStatusLogDTO> logs = exe.execute("O1");

        assertEquals(1, logs.size());
        assertNull(logs.get(0).fromStatus());
        assertEquals("CREATED", logs.get(0).toStatus());
    }

    @Test
    @DisplayName("订单不存在 -> B_ORDER_NOT_FOUND，不查流水")
    void logs_orderNotFound() {
        when(orderGateway.findByOrderNo("O404")).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> exe.execute("O404"));

        assertEquals(ErrorCode.B_ORDER_NOT_FOUND.getCode(), ex.getCode());
        verify(orderStatusLogGateway, never()).findByOrderNo(anyString());
    }
}

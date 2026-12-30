package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.app.dto.GetOrderQry;
import com.lion.orderplatform.order.app.dto.ListOrdersQry;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.domain.gateway.IdempotencyGateway;
import com.lion.orderplatform.order.domain.gateway.IdempotencyRecord;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderQryExeTest {

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private IdempotencyGateway idempotencyGateway;

    private GetOrderQryExe getOrderQryExe;
    private ListOrdersQryExe listOrdersQryExe;
    private FindOrderByIdempotencyKeyQryExe findByIdempotencyKeyQryExe;

    @BeforeEach
    void setUp() {
        getOrderQryExe = new GetOrderQryExe(orderGateway);
        listOrdersQryExe = new ListOrdersQryExe(orderGateway);
        findByIdempotencyKeyQryExe = new FindOrderByIdempotencyKeyQryExe(idempotencyGateway, orderGateway);
    }

    private static Order order(String orderNo) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, orderNo, 1001L, Money.of(1199800L), OrderStatus.PENDING_PAYMENT,
                now.plusMinutes(30), now, List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)));
    }

    @Test
    @DisplayName("GetOrderQryExe: 订单存在 -> 返回 DTO")
    void get_found() {
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1"));

        OrderDTO dto = getOrderQryExe.execute(new GetOrderQry("O1"));

        assertEquals("O1", dto.orderNo());
        assertEquals(OrderStatus.PENDING_PAYMENT.name(), dto.status());
        assertEquals(1, dto.items().size());
    }

    @Test
    @DisplayName("GetOrderQryExe: 订单不存在 -> B_ORDER_NOT_FOUND")
    void get_notFound() {
        when(orderGateway.findByOrderNo("O404")).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> getOrderQryExe.execute(new GetOrderQry("O404")));

        assertEquals(ErrorCode.B_ORDER_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("ListOrdersQryExe: 缺少 userId -> B_BAD_REQUEST")
    void list_missingUserId() {
        BizException ex = assertThrows(BizException.class,
                () -> listOrdersQryExe.execute(new ListOrdersQry(null, 1, 10)));

        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("ListOrdersQryExe: page/size 越界被夹到合法范围（page>=1, 1<=size<=100）")
    void list_clampsPaging() {
        when(orderGateway.listByUser(1001L, 1, 100)).thenReturn(List.of(order("O1")));

        List<OrderDTO> list = listOrdersQryExe.execute(new ListOrdersQry(1001L, 0, 500));

        assertEquals(1, list.size());
        verify(orderGateway).listByUser(1001L, 1, 100);
    }

    @Test
    @DisplayName("ExpiredOrdersQryExe: 返回过期订单的订单号列表")
    void expiredOrders_mapsOrderNos() {
        when(orderGateway.findExpiredPending(100)).thenReturn(List.of(order("O1"), order("O2")));

        List<String> orderNos = new ExpiredOrdersQryExe(orderGateway).execute(100);

        assertEquals(List.of("O1", "O2"), orderNos);
    }

    @Test
    @DisplayName("FindOrderByIdempotencyKeyQryExe: 命中幂等键 -> 返回对应订单")
    void findByKey_found() {
        when(idempotencyGateway.find("key-1")).thenReturn(new IdempotencyRecord("key-1", "O1"));
        when(orderGateway.findByOrderNo("O1")).thenReturn(order("O1"));

        OrderDTO dto = findByIdempotencyKeyQryExe.execute("key-1");

        assertEquals("O1", dto.orderNo());
    }

    @Test
    @DisplayName("FindOrderByIdempotencyKeyQryExe: 无记录 / 处理中 / 订单缺失 -> null")
    void findByKey_absent() {
        when(idempotencyGateway.find("k-none")).thenReturn(null);
        when(idempotencyGateway.find("k-inflight")).thenReturn(new IdempotencyRecord("k-inflight", null));
        when(idempotencyGateway.find("k-orphan")).thenReturn(new IdempotencyRecord("k-orphan", "O404"));
        when(orderGateway.findByOrderNo("O404")).thenReturn(null);

        assertNull(findByIdempotencyKeyQryExe.execute("k-none"));
        assertNull(findByIdempotencyKeyQryExe.execute("k-inflight"));
        assertNull(findByIdempotencyKeyQryExe.execute("k-orphan"));
        verify(orderGateway).findByOrderNo("O404");
    }
}

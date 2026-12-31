package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.app.dto.ListOrdersCursorQry;
import com.lion.orderplatform.order.app.dto.OrderCursorPage;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ListOrdersCursorQryExeTest {

    @Mock
    private OrderGateway orderGateway;

    private ListOrdersCursorQryExe exe;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        exe = new ListOrdersCursorQryExe(orderGateway);
    }

    private static Order order(long id, LocalDateTime createdAt) {
        return new Order(id, "O07-" + id, 1001L, Money.of(100L), OrderStatus.PAID, createdAt.plusMinutes(30), createdAt, List.of());
    }

    @Test
    @DisplayName("非法游标 → B_BAD_REQUEST，且不查库")
    void invalidCursorRejected() {
        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new ListOrdersCursorQry(1001L, "not-a-cursor!!", 10)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
        verify(orderGateway, never()).listByUserAfter(any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("hasMore：多取 1 条判断，nextCursor 指向本页最后一条 (created_at,id)")
    void hasMoreAndNextCursor() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 31, 10, 0, 0);
        when(orderGateway.listByUserAfter(eq(1001L), eq(null), eq(null), eq(4))).thenReturn(List.of(
                order(4, base), order(3, base.minusSeconds(1)), order(2, base.minusSeconds(2)), order(1, base.minusSeconds(3))));
        OrderCursorPage page = exe.execute(new ListOrdersCursorQry(1001L, null, 3));
        assertEquals(3, page.items().size());
        assertTrue(page.hasMore());
        assertNotNull(page.nextCursor());
        assertTrue(page.nextCursor().matches("[A-Za-z0-9_-]+"), "cursor must be URL-safe, no padding");

        String raw = new String(Base64.getUrlDecoder().decode(page.nextCursor()), StandardCharsets.UTF_8);
        long millis = base.minusSeconds(2).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        assertEquals(millis + ":2", raw);
    }

    @Test
    @DisplayName("最后一页：返回条数 <= size → hasMore=false、nextCursor=null")
    void lastPageHasNoCursor() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 31, 10, 0, 0);
        when(orderGateway.listByUserAfter(eq(1001L), eq(null), eq(null), eq(4))).thenReturn(List.of(order(2, base), order(1, base.minusSeconds(1))));
        OrderCursorPage page = exe.execute(new ListOrdersCursorQry(1001L, null, 3));
        assertEquals(2, page.items().size());
        assertFalse(page.hasMore());
        assertNull(page.nextCursor());
    }

    @Test
    @DisplayName("游标解析回 (created_at, id) 作为查询条件")
    void cursorDecodedToCondition() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 31, 10, 0, 0);
        long millis = base.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        String cursor = Base64.getUrlEncoder().withoutPadding()
                .encodeToString((millis + ":777").getBytes(StandardCharsets.UTF_8));
        when(orderGateway.listByUserAfter(eq(1001L), any(), any(), eq(3))).thenReturn(List.of());

        OrderCursorPage page = exe.execute(new ListOrdersCursorQry(1001L, cursor, 2));

        ArgumentCaptor<LocalDateTime> time = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<Long> id = ArgumentCaptor.forClass(Long.class);
        verify(orderGateway).listByUserAfter(eq(1001L), time.capture(), id.capture(), eq(3));
        assertEquals(base, time.getValue());
        assertEquals(777L, id.getValue());
        assertTrue(page.items().isEmpty());
        assertFalse(page.hasMore());
    }

    @Test
    @DisplayName("size 上限 100（查询时多取 1 条）")
    void sizeCapped() {
        when(orderGateway.listByUserAfter(eq(1001L), eq(null), eq(null), eq(101))).thenReturn(List.of());
        exe.execute(new ListOrdersCursorQry(1001L, null, 1000));
        verify(orderGateway).listByUserAfter(eq(1001L), eq(null), eq(null), eq(101));
    }

    @Test
    @DisplayName("缺少 userId → B_BAD_REQUEST")
    void userIdRequired() {
        assertThrows(BizException.class, () -> exe.execute(new ListOrdersCursorQry(null, null, 10)));
    }
}

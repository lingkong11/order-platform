package com.lion.orderplatform.order.domain.order;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderTest {

    private static Order newOrder() {
        LocalDateTime now = LocalDateTime.now();
        return Order.create(1L, "O1", 1001L,
                List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)),
                now, now.plusMinutes(30));
    }

    @Test
    @DisplayName("create: 总金额 = 各明细 单价×数量 之和，初始状态 CREATED")
    void create_calculatesTotalAndInitialStatus() {
        Order order = Order.create(1L, "O1", 1001L, List.of(
                new OrderItem(1L, "iPhone 16", Money.of(599900L), 2),
                new OrderItem(2L, "Case", Money.of(9900L), 1)),
                LocalDateTime.now(), LocalDateTime.now().plusMinutes(30));

        assertEquals(1209700L, order.totalAmount().cents());
        assertEquals(OrderStatus.CREATED, order.status());
        assertEquals(2, order.items().size());
    }

    @Test
    @DisplayName("markPendingPayment: CREATED -> PENDING_PAYMENT")
    void markPendingPayment_fromCreated() {
        Order order = newOrder();
        order.markPendingPayment();
        assertEquals(OrderStatus.PENDING_PAYMENT, order.status());
    }

    @Test
    @DisplayName("markPaid: PENDING_PAYMENT -> PAID")
    void markPaid_fromPendingPayment() {
        Order order = newOrder();
        order.markPendingPayment();
        order.markPaid();
        assertEquals(OrderStatus.PAID, order.status());
    }

    @Test
    @DisplayName("cancel: CREATED 可直接取消")
    void cancel_fromCreated() {
        Order order = newOrder();
        order.cancel();
        assertEquals(OrderStatus.CANCELLED, order.status());
    }

    @Test
    @DisplayName("cancel: 已支付订单不可取消（抛 B_ORDER_STATUS_INVALID，状态不变）")
    void cancel_fromPaid_throws() {
        Order order = newOrder();
        order.markPendingPayment();
        order.markPaid();

        BizException ex = assertThrows(BizException.class, order::cancel);

        assertEquals(ErrorCode.B_ORDER_STATUS_INVALID.getCode(), ex.getCode());
        assertEquals(OrderStatus.PAID, order.status());
    }

    @Test
    @DisplayName("不能跳过支付：CREATED 直接 markPaid 被拒")
    void markPaid_fromCreated_throws() {
        Order order = newOrder();
        BizException ex = assertThrows(BizException.class, order::markPaid);
        assertEquals(ErrorCode.B_ORDER_STATUS_INVALID.getCode(), ex.getCode());
        assertEquals(OrderStatus.CREATED, order.status());
    }

    @Test
    @DisplayName("终态不可再迁移：CANCELLED 不能再取消")
    void cancel_fromCancelled_throws() {
        Order order = newOrder();
        order.cancel();
        assertThrows(BizException.class, order::cancel);
    }

    @Test
    @DisplayName("applyRefund: 部分退款保持 PAID 并累计；累计等于应付时迁移为 REFUNDED")
    void applyRefund_partialThenFull() {
        Order order = Order.create(1L, "O1", 1001L,
                List.of(new OrderItem(1L, "A", Money.of(600L), 1), new OrderItem(2L, "B", Money.of(400L), 1)),
                LocalDateTime.now(), LocalDateTime.now().plusMinutes(30));
        order.markPendingPayment();
        order.markPaid();

        order.applyRefund(300L);
        assertEquals(OrderStatus.PAID, order.status());
        assertEquals(300L, order.refundedAmount());

        order.applyRefund(700L);
        assertEquals(OrderStatus.REFUNDED, order.status());
        assertEquals(1000L, order.refundedAmount());
    }

    @Test
    @DisplayName("applyRefund: 超出应付金额 -> B_REFUND_AMOUNT_EXCEEDED")
    void applyRefund_exceedsTotal() {
        Order order = Order.create(1L, "O1", 1001L,
                List.of(new OrderItem(1L, "A", Money.of(1000L), 1)), LocalDateTime.now(), LocalDateTime.now().plusMinutes(30));
        order.markPendingPayment();
        order.markPaid();
        order.applyRefund(800L);

        BizException ex = assertThrows(BizException.class, () -> order.applyRefund(300L));
        assertEquals(ErrorCode.B_REFUND_AMOUNT_EXCEEDED.getCode(), ex.getCode());
        assertEquals(800L, order.refundedAmount());
    }

    @Test
    @DisplayName("applyRefund: 非 PAID 状态（如已取消）-> B_ORDER_STATUS_INVALID")
    void applyRefund_requiresPaid() {
        Order order = Order.create(1L, "O1", 1001L,
                List.of(new OrderItem(1L, "A", Money.of(1000L), 1)), LocalDateTime.now(), LocalDateTime.now().plusMinutes(30));
        order.markPendingPayment();
        order.cancel();

        BizException ex = assertThrows(BizException.class, () -> order.applyRefund(100L));
        assertEquals(ErrorCode.B_ORDER_STATUS_INVALID.getCode(), ex.getCode());
    }
}

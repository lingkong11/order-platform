package com.lion.orderplatform.common.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderStatusTest {

    @Test
    void allowsHappyPathTransitions() {
        assertTrue(OrderStatus.CREATED.canTransitionTo(OrderStatus.PENDING_PAYMENT));
        assertTrue(OrderStatus.PENDING_PAYMENT.canTransitionTo(OrderStatus.PAID));
        assertTrue(OrderStatus.PAID.canTransitionTo(OrderStatus.SHIPPED));
        assertTrue(OrderStatus.SHIPPED.canTransitionTo(OrderStatus.COMPLETED));
    }

    @Test
    void allowsCancellationBeforePaymentOnly() {
        assertTrue(OrderStatus.CREATED.canTransitionTo(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.PENDING_PAYMENT.canTransitionTo(OrderStatus.CANCELLED));
        assertFalse(OrderStatus.PAID.canTransitionTo(OrderStatus.CANCELLED));
        assertFalse(OrderStatus.COMPLETED.canTransitionTo(OrderStatus.CANCELLED));
    }

    @Test
    void terminalStatesHaveNoOutgoingTransitions() {
        for (OrderStatus target : OrderStatus.values()) {
            assertFalse(OrderStatus.COMPLETED.canTransitionTo(target));
            assertFalse(OrderStatus.CANCELLED.canTransitionTo(target));
        }
    }

    @Test
    void rejectsSkippingPayment() {
        assertFalse(OrderStatus.CREATED.canTransitionTo(OrderStatus.PAID));
        assertFalse(OrderStatus.PENDING_PAYMENT.canTransitionTo(OrderStatus.SHIPPED));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("已支付可全额退款 -> REFUNDED；REFUNDED 为终态")
    void refundTransitions() {
        assertTrue(OrderStatus.PAID.canTransitionTo(OrderStatus.REFUNDED));
        assertFalse(OrderStatus.PENDING_PAYMENT.canTransitionTo(OrderStatus.REFUNDED));
        assertFalse(OrderStatus.SHIPPED.canTransitionTo(OrderStatus.REFUNDED));
        for (OrderStatus target : OrderStatus.values()) {
            assertFalse(OrderStatus.REFUNDED.canTransitionTo(target));
        }
    }
}

package com.lion.orderplatform.order.domain.order;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyTest {

    @Test
    @DisplayName("plus: 两个金额相加")
    void plus_addsCents() {
        assertEquals(2500L, Money.of(1000L).plus(Money.of(1500L)).cents());
    }

    @Test
    @DisplayName("multiply: 单价 × 数量")
    void multiply_byQty() {
        assertEquals(1199800L, Money.of(599900L).multiply(2).cents());
    }

    @Test
    @DisplayName("负数金额被拒绝")
    void negativeRejected() {
        assertThrows(IllegalArgumentException.class, () -> Money.of(-1L));
    }

    @Test
    @DisplayName("溢出抛 ArithmeticException（不静默截断）")
    void overflowThrows() {
        assertThrows(ArithmeticException.class, () -> Money.of(Long.MAX_VALUE).multiply(2));
    }
}

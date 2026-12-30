package com.lion.orderplatform.inventory.domain.stock;

import com.lion.orderplatform.common.enums.ReservationStatus;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StockTest {

    @Test
    @DisplayName("hasEnough: 可用库存 >= 需求数量")
    void hasEnough() {
        Stock stock = new Stock(1L, "SKU", 10, 5);
        assertTrue(stock.hasEnough(5));
        assertFalse(stock.hasEnough(6));
    }

    @Test
    @DisplayName("不变量：可用库存不得为负、不得超过总库存")
    void invariants() {
        assertThrows(IllegalArgumentException.class, () -> new Stock(1L, "SKU", 10, -1));
        assertThrows(IllegalArgumentException.class, () -> new Stock(1L, "SKU", 10, 11));
    }

    @Test
    @DisplayName("StockReservation: RESERVED 可释放；CONFIRMED/RELEASED 视为已占用或终态")
    void reservationStates() {
        StockReservation reserved = StockReservation.reserved(1L, "O1", 1L, 2);
        assertTrue(reserved.isReserved());
        assertTrue(reserved.isActive());

        StockReservation confirmed = new StockReservation(1L, "O1", 1L, 2,
                ReservationStatus.CONFIRMED);
        assertFalse(confirmed.isReserved());
        assertTrue(confirmed.isActive());

        StockReservation released = new StockReservation(1L, "O1", 1L, 2,
                ReservationStatus.RELEASED);
        assertFalse(released.isReserved());
        assertFalse(released.isActive());
    }
}

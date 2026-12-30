package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.ReservationStatus;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import com.lion.orderplatform.inventory.domain.stock.StockReservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RestockStockCmdExeTest {

    @Mock
    private StockGateway stockGateway;
    @Mock
    private StockReservationGateway reservationGateway;
    @Mock
    private StockCacheGateway stockCacheGateway;
    @Mock
    private StockBucketGateway stockBucketGateway;

    private RestockStockCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new RestockStockCmdExe(stockGateway, reservationGateway, stockCacheGateway, stockBucketGateway);
    }

    private static StockReservation reservation(long id, String orderNo, ReservationStatus status) {
        return new StockReservation(id, orderNo, 1L, 2, status);
    }

    @Test
    @DisplayName("restock: CONFIRMED 预扣 -> RELEASED，回补 DB 与 Redis 库存")
    void restock_confirmedRestoresStock() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation(1L, "O1", ReservationStatus.CONFIRMED)));
        when(reservationGateway.restockIfConfirmed(1L)).thenReturn(true);

        exe.execute("O1");

        verify(stockGateway).restore(1L, 2);
        verify(stockCacheGateway).refund(1L, 2);
    }

    @Test
    @DisplayName("restock: 已 RELEASED（重复调用）-> 幂等，不回补")
    void restock_alreadyReleasedIsNoop() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation(1L, "O1", ReservationStatus.RELEASED)));

        exe.execute("O1");

        verify(reservationGateway, never()).restockIfConfirmed(anyLong());
        verify(stockGateway, never()).restore(anyLong(), anyInt());
        verify(stockCacheGateway, never()).refund(anyLong(), anyInt());
    }

    @Test
    @DisplayName("restock: RESERVED（未确认）-> 不回补，记录保持 RESERVED")
    void restock_reservedUntouched() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation(1L, "O1", ReservationStatus.RESERVED)));

        exe.execute("O1");

        verify(reservationGateway, never()).restockIfConfirmed(anyLong());
        verify(stockGateway, never()).restore(anyLong(), anyInt());
    }

    @Test
    @DisplayName("restock: CAS 落空（并发已处理）-> 不回补")
    void restock_casLost_noRestore() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation(1L, "O1", ReservationStatus.CONFIRMED)));
        when(reservationGateway.restockIfConfirmed(1L)).thenReturn(false);

        exe.execute("O1");

        verify(stockGateway, never()).restore(anyLong(), anyInt());
        verify(stockCacheGateway, never()).refund(anyLong(), anyInt());
    }

    @Test
    @DisplayName("restock: 无预扣记录 -> B_RESERVATION_NOT_FOUND")
    void restock_noReservation() {
        when(reservationGateway.findByOrderNo("O404")).thenReturn(List.of());

        BizException ex = assertThrows(BizException.class, () -> exe.execute("O404"));
        assertEquals(ErrorCode.B_RESERVATION_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("restock: 空订单号 -> B_BAD_REQUEST")
    void restock_blankOrderNo() {
        BizException ex = assertThrows(BizException.class, () -> exe.execute(" "));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("restock: 分桶预扣 -> 回补到原桶")
    void restock_restoresToOriginalBucket() {
        when(reservationGateway.findByOrderNo("O1")).thenReturn(List.of(
                new StockReservation(1L, "O1", 1L, 2, ReservationStatus.CONFIRMED, 1)));
        when(reservationGateway.restockIfConfirmed(1L)).thenReturn(true);

        exe.execute("O1");

        verify(stockBucketGateway).restore(1L, 1, 2);
        verify(stockGateway, never()).restore(anyLong(), anyInt());
    }
}

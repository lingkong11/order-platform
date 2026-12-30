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
class ReleaseStockCmdExeTest {

    @Mock
    private StockGateway stockGateway;
    @Mock
    private StockReservationGateway reservationGateway;
    @Mock
    private StockCacheGateway stockCacheGateway;
    @Mock
    private StockBucketGateway stockBucketGateway;

    private ReleaseStockCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new ReleaseStockCmdExe(stockGateway, reservationGateway, stockCacheGateway, stockBucketGateway);
    }

    private static StockReservation reservation(String orderNo, long skuId, int qty, ReservationStatus status) {
        return new StockReservation(1L, orderNo, skuId, qty, status);
    }

    @Test
    @DisplayName("release: RESERVED -> RELEASED，回补 DB 与 Redis 库存")
    void release_restoresStock() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.RESERVED)));
        when(reservationGateway.releaseIfReserved(1L)).thenReturn(true);

        exe.execute("O1");

        verify(reservationGateway).releaseIfReserved(1L);
        verify(stockGateway).restore(1L, 2);
        verify(stockCacheGateway).refund(1L, 2);
    }

    @Test
    @DisplayName("release: 已释放 -> 幂等，不重复回补")
    void release_alreadyReleasedIsNoop() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.RELEASED)));

        exe.execute("O1");

        verify(reservationGateway, never()).releaseIfReserved(anyLong());
        verify(stockGateway, never()).restore(anyLong(), anyInt());
        verify(stockCacheGateway, never()).refund(anyLong(), anyInt());
    }

    @Test
    @DisplayName("release: 已确认（支付成功）-> 不释放")
    void release_confirmedReservationSkipped() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.CONFIRMED)));

        exe.execute("O1");

        verify(stockGateway, never()).restore(anyLong(), anyInt());
        verify(stockCacheGateway, never()).refund(anyLong(), anyInt());
    }

    @Test
    @DisplayName("release: CAS 落空（并发释放已处理）-> 不回补库存")
    void release_casLost_noRestore() {
        when(reservationGateway.findByOrderNo("O1"))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.RESERVED)));
        when(reservationGateway.releaseIfReserved(1L)).thenReturn(false);

        exe.execute("O1");

        verify(stockGateway, never()).restore(anyLong(), anyInt());
        verify(stockCacheGateway, never()).refund(anyLong(), anyInt());
    }

    @Test
    @DisplayName("release: 无预扣记录 -> B_RESERVATION_NOT_FOUND")
    void release_noReservationThrows() {
        when(reservationGateway.findByOrderNo("O404")).thenReturn(List.of());

        BizException ex = assertThrows(BizException.class, () -> exe.execute("O404"));

        assertEquals(ErrorCode.B_RESERVATION_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("release: 空订单号 -> B_BAD_REQUEST")
    void release_blankOrderNo() {
        BizException ex = assertThrows(BizException.class, () -> exe.execute(" "));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("release: 分桶预扣 -> 回补到原桶（不走单行库存）")
    void release_restoresToOriginalBucket() {
        when(reservationGateway.findByOrderNo("O1")).thenReturn(List.of(
                new StockReservation(1L, "O1", 1L, 2, ReservationStatus.RESERVED, 2)));
        when(reservationGateway.releaseIfReserved(1L)).thenReturn(true);

        exe.execute("O1");

        verify(stockBucketGateway).restore(1L, 2, 2);
        verify(stockGateway, never()).restore(anyLong(), anyInt());
        verify(stockCacheGateway).refund(1L, 2);
    }
}

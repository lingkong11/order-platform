package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.app.dto.ReserveStockCmd;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import com.lion.orderplatform.inventory.domain.stock.StockDeductOutcome;
import com.lion.orderplatform.inventory.domain.stock.StockReservation;
import com.lion.orderplatform.common.enums.ReservationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReserveStockCmdExeTest {

    @Mock
    private StockGateway stockGateway;
    @Mock
    private StockReservationGateway reservationGateway;
    @Mock
    private StockCacheGateway stockCacheGateway;
    @Mock
    private StockBucketGateway stockBucketGateway;

    private ReserveStockCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new ReserveStockCmdExe(stockGateway, reservationGateway, stockCacheGateway, stockBucketGateway);
    }

    private static Stock stock(long skuId, int available) {
        return new Stock(skuId, "SKU-" + skuId, available, available);
    }

    private static StockReservation reservation(String orderNo, long skuId, int qty, ReservationStatus status) {
        return new StockReservation(1L, orderNo, skuId, qty, status);
    }

    private static ReserveStockCmd cmd(String orderNo, long skuId, int qty) {
        return new ReserveStockCmd(orderNo, List.of(new ReserveStockCmd.ReserveItem(skuId, qty)));
    }

    // ------------------------------------------------------------ reserve

    @Test
    @DisplayName("reserve: 库存充足 -> Redis 预扣 + DB 扣减 + 写预扣流水")
    void reserve_happyPath() {
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 10));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.DEDUCTED);
        when(stockGateway.deduct(1L, 2)).thenReturn(true);

        exe.execute(cmd("O1", 1L, 2));

        verify(stockGateway).deduct(1L, 2);
        verify(reservationGateway).save(any(StockReservation.class));
    }

    @Test
    @DisplayName("reserve: Redis 判定库存不足 -> 抛 B_STOCK_INSUFFICIENT，不扣 DB")
    void reserve_insufficientStock() {
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 10));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.INSUFFICIENT);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 1L, 2)));

        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(stockGateway, never()).deduct(anyLong(), anyInt());
        verify(reservationGateway, never()).save(any());
    }

    @Test
    @DisplayName("reserve: Redis key 不存在（NO_KEY）-> 降级为 DB 条件更新")
    void reserve_fallsBackToDatabaseWhenRedisKeyMissing() {
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 10));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.NO_KEY);
        when(stockGateway.deduct(1L, 2)).thenReturn(true);

        exe.execute(cmd("O1", 1L, 2));

        verify(stockGateway).deduct(1L, 2);
        verify(reservationGateway).save(any(StockReservation.class));
        verify(stockCacheGateway, never()).refund(anyLong(), anyInt());
    }

    @Test
    @DisplayName("reserve: DB 条件更新失败（并发扣减后库存不足）-> 回补 Redis 并抛 B_STOCK_INSUFFICIENT")
    void reserve_dbConditionalUpdateFails_refundsRedis() {
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 10));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.DEDUCTED);
        when(stockGateway.deduct(1L, 2)).thenReturn(false);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 1L, 2)));

        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(stockCacheGateway).refund(1L, 2);
        verify(reservationGateway, never()).save(any());
    }

    @Test
    @DisplayName("reserve: 同一订单重复预扣 -> 幂等返回，不重复扣减")
    void reserve_idempotentForReservedOrder() {
        when(reservationGateway.find("O1", 1L))
                .thenReturn(reservation("O1", 1L, 2, ReservationStatus.RESERVED));

        exe.execute(cmd("O1", 1L, 2));

        verify(stockGateway, never()).findById(anyLong());
        verify(stockGateway, never()).deduct(anyLong(), anyInt());
        verify(reservationGateway, never()).save(any());
    }

    @Test
    @DisplayName("reserve: 预扣已释放的订单再次预扣 -> B_RESERVATION_RELEASED")
    void reserve_releasedReservationRejected() {
        when(reservationGateway.find("O1", 1L))
                .thenReturn(reservation("O1", 1L, 2, ReservationStatus.RELEASED));

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 1L, 2)));

        assertEquals(ErrorCode.B_RESERVATION_RELEASED.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("reserve: SKU 不存在 -> B_STOCK_NOT_FOUND")
    void reserve_stockNotFound() {
        when(reservationGateway.find("O1", 99L)).thenReturn(null);
        when(stockGateway.findById(99L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 99L, 1)));

        assertEquals(ErrorCode.B_STOCK_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("reserve: DB 可用库存不足 -> B_STOCK_INSUFFICIENT（不动 Redis）")
    void reserve_dbAvailableInsufficient() {
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 1));

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 1L, 2)));

        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(stockCacheGateway, never()).tryDeduct(anyLong(), anyInt());
        verify(stockGateway, never()).deduct(anyLong(), anyInt());
    }

    @Test
    @DisplayName("reserve: 多 SKU 中第二个失败 -> 第一个已预扣的 Redis 扣减被补偿回补")
    void reserve_partialFailureCompensatesPreviousItem() {
        when(reservationGateway.find(anyString(), anyLong())).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 10));
        when(stockGateway.findById(2L)).thenReturn(stock(2L, 0));
        when(stockCacheGateway.tryDeduct(1L, 1)).thenReturn(StockDeductOutcome.DEDUCTED);
        when(stockGateway.deduct(1L, 1)).thenReturn(true);

        ReserveStockCmd multi = new ReserveStockCmd("O2", List.of(
                new ReserveStockCmd.ReserveItem(1L, 1),
                new ReserveStockCmd.ReserveItem(2L, 1)));

        BizException ex = assertThrows(BizException.class, () -> exe.execute(multi));

        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        // 只对 sku1 扣减一次 DB，并补偿回补了一次 Redis
        verify(stockGateway, times(1)).deduct(anyLong(), anyInt());
        verify(stockCacheGateway).refund(1L, 1);
        verify(reservationGateway, times(1)).save(any());
    }

    @Test
    @DisplayName("reserve: 预扣流水插入冲突（并发重复预扣）-> 回补 Redis 并抛 B_IDEMPOTENT_CONFLICT")
    void reserve_duplicateReservationRefundsRedis() {
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(stock(1L, 10));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.DEDUCTED);
        when(stockGateway.deduct(1L, 2)).thenReturn(true);
        doThrow(new DuplicateKeyException("dup")).when(reservationGateway).save(any());

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 1L, 2)));

        assertEquals(ErrorCode.B_IDEMPOTENT_CONFLICT.getCode(), ex.getCode());
        verify(stockCacheGateway).refund(1L, 2);
    }

    @Test
    @DisplayName("reserve: 缺少 orderNo / items -> B_BAD_REQUEST")
    void reserve_invalidRequest() {
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(),
                assertThrows(BizException.class, () -> exe.execute(new ReserveStockCmd(" ", List.of()))).getCode());
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(),
                assertThrows(BizException.class, () -> exe.execute(new ReserveStockCmd("O1", List.of()))).getCode());
    }

    @Test
    @DisplayName("reserve: 明细数量非法（qty<=0）-> B_BAD_REQUEST")
    void reserve_invalidItem() {
        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(cmd("O1", 1L, 0)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("reserve: 分桶模式起始桶不足 -> 顺序探测命中下一个桶，预扣记录写入桶号")
    void reserve_bucketProbing() {
        int bucketCount = 3;
        int start = Math.floorMod(("O1:1").hashCode(), bucketCount);
        int second = (start + 1) % bucketCount;
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(new Stock(1L, "SKU", 10, 10, bucketCount));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.NO_KEY);
        when(stockBucketGateway.deduct(1L, start, 2)).thenReturn(false);
        when(stockBucketGateway.deduct(1L, second, 2)).thenReturn(true);

        exe.execute(cmd("O1", 1L, 2));

        ArgumentCaptor<StockReservation> captor = ArgumentCaptor.forClass(StockReservation.class);
        verify(reservationGateway).save(captor.capture());
        assertEquals(second, captor.getValue().bucketNo());
        verify(stockGateway, never()).deduct(anyLong(), anyInt());
    }

    @Test
    @DisplayName("reserve: 分桶模式全部桶都不足 -> B_STOCK_INSUFFICIENT")
    void reserve_bucketsExhausted() {
        int bucketCount = 2;
        when(reservationGateway.find("O1", 1L)).thenReturn(null);
        when(stockGateway.findById(1L)).thenReturn(new Stock(1L, "SKU", 10, 10, bucketCount));
        when(stockCacheGateway.tryDeduct(1L, 2)).thenReturn(StockDeductOutcome.NO_KEY);
        when(stockBucketGateway.deduct(anyLong(), anyInt(), anyInt())).thenReturn(false);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("O1", 1L, 2)));
        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(reservationGateway, never()).save(any());
    }
}

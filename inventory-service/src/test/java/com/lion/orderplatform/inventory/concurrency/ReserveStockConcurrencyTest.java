package com.lion.orderplatform.inventory.concurrency;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.app.dto.ReserveStockCmd;
import com.lion.orderplatform.inventory.app.executor.command.ReserveStockCmdExe;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.stock.StockDeductOutcome;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockBucketGatewayImpl;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockBucketMapper;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockGatewayImpl;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockMapper;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockReservationGatewayImpl;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockReservationMapper;
import com.lion.orderplatform.inventory.testsupport.H2Db;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * 并发预扣（H2 真实 SQL + 事务 + 条件更新）：库存 10，50 个线程各预扣 1 件。
 * Redis 用 NO_KEY 桩（等价「Redis 不可用降级」），验证仅靠 DB 条件更新也不超卖。
 */
class ReserveStockConcurrencyTest {

    private static H2Db db;
    private static StockGatewayImpl stockGateway;
    private static StockReservationGatewayImpl reservationGateway;
    private static StockBucketGateway stockBucketGateway;
    private static StockCacheGateway degradeCache;

    private ReserveStockCmdExe exe;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("inventory_concurrency")
                .registerMappers(StockMapper.class, StockReservationMapper.class, StockBucketMapper.class)
                .runScript("h2/schema.sql");
        stockGateway = new StockGatewayImpl(db.mapper(StockMapper.class), db.mapper(StockBucketMapper.class));
        reservationGateway = new StockReservationGatewayImpl(db.mapper(StockReservationMapper.class));
        stockBucketGateway = new StockBucketGatewayImpl(db.mapper(StockBucketMapper.class));
        degradeCache = mock(StockCacheGateway.class);
        lenient().when(degradeCache.tryDeduct(anyLong(), anyInt())).thenReturn(StockDeductOutcome.NO_KEY);
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        db.exec("DELETE FROM t_stock_reservation");
        db.exec("DELETE FROM t_stock");
        db.exec("INSERT INTO t_stock (sku_id, sku_name, total_stock, available_stock, version, updated_at) "
                + "VALUES (1, 'iPhone 16', 10, 10, 0, CURRENT_TIMESTAMP)");
        exe = new ReserveStockCmdExe(stockGateway, reservationGateway, degradeCache, stockBucketGateway);
    }

    @Test
    @DisplayName("并发预扣不超卖：库存 10，50 线程各预扣 1 件 -> 恰 10 次成功，可用库存为 0")
    void concurrentReserve_noOversell() throws Exception {
        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            String orderNo = "O" + i;
            pool.submit(() -> {
                try {
                    start.await();
                    db.inTx(() -> exe.execute(new ReserveStockCmd(orderNo,
                            List.of(new ReserveStockCmd.ReserveItem(1L, 1)))));
                    success.incrementAndGet();
                } catch (BizException e) {
                    if (ErrorCode.B_STOCK_INSUFFICIENT.getCode().equals(e.getCode())) {
                        insufficient.incrementAndGet();
                    } else {
                        throw e;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "concurrent reserves did not finish in time");
        pool.shutdownNow();

        assertEquals(10, success.get(), "exactly 10 reservations should succeed");
        assertEquals(40, insufficient.get(), "the rest should be rejected as insufficient");
        assertEquals(0, db.count("SELECT available_stock FROM t_stock WHERE sku_id = 1"));
        assertEquals(10, db.count("SELECT COUNT(*) FROM t_stock_reservation WHERE status = 'RESERVED'"));
    }
}

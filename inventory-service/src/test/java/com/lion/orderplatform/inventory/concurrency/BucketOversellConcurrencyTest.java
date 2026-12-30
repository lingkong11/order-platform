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
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * 分桶并发（H2 真实 SQL）：SKU 开启 4 桶（3+3+2+2=10），50 线程各预扣 1 件 -> 恰 10 次成功，桶不为负。
 */
class BucketOversellConcurrencyTest {

    private static H2Db db;
    private static StockGatewayImpl stockGateway;
    private static StockReservationGatewayImpl reservationGateway;
    private static StockBucketGateway stockBucketGateway;
    private static StockCacheGateway degradeCache;

    private ReserveStockCmdExe exe;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("inventory_bucket_concurrency")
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
        db.exec("DELETE FROM t_stock_bucket");
        db.exec("DELETE FROM t_stock");
        db.exec("INSERT INTO t_stock (sku_id, sku_name, total_stock, available_stock, bucket_count, version, updated_at) "
                + "VALUES (1, 'iPhone 16', 10, 10, 4, 0, CURRENT_TIMESTAMP)");
        db.exec("INSERT INTO t_stock_bucket (sku_id, bucket_no, available_stock) VALUES "
                + "(1, 0, 3), (1, 1, 3), (1, 2, 2), (1, 3, 2)");
        exe = new ReserveStockCmdExe(stockGateway, reservationGateway, degradeCache, stockBucketGateway);
    }

    @Test
    @DisplayName("分桶并发不超卖：4 桶共 10，50 线程各预扣 1 -> 恰 10 成功、桶无负数、预扣都记录桶号")
    void concurrentBucketReserve_noOversell() throws Exception {
        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            String orderNo = "OB" + i;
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
        assertTrue(done.await(30, TimeUnit.SECONDS), "concurrent bucket reserves did not finish in time");
        pool.shutdownNow();

        assertEquals(10, success.get(), "exactly 10 reservations should succeed across buckets");
        assertEquals(40, insufficient.get());
        assertEquals(0, db.count("SELECT SUM(available_stock) FROM t_stock_bucket WHERE sku_id = 1"));
        assertEquals(0, db.count("SELECT COUNT(*) FROM t_stock_bucket WHERE sku_id = 1 AND available_stock < 0"));
        assertEquals(10, db.count("SELECT COUNT(*) FROM t_stock_reservation WHERE status = 'RESERVED'"));
        assertEquals(0, db.count("SELECT COUNT(*) FROM t_stock_reservation WHERE bucket_no IS NULL"));
        for (Map<String, Object> row : db.query("SELECT bucket_no, COUNT(*) AS c FROM t_stock_reservation GROUP BY bucket_no")) {
            assertNotNull(row.get("bucket_no"));
            // 每个桶被扣数量不超过该桶初始量
            int bucketNo = ((Number) row.get("bucket_no")).intValue();
            int initial = bucketNo < 2 ? 3 : 2;
            assertTrue(((Number) row.get("c")).intValue() <= initial);
        }
    }
}

package com.lion.orderplatform.inventory.concurrency;

import com.lion.orderplatform.inventory.app.executor.command.ReconcileStockCmdExe;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.infrastructure.persistence.ReconcileDiffMapper;
import com.lion.orderplatform.inventory.infrastructure.persistence.ReconcileGatewayImpl;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockBucketMapper;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockGatewayImpl;
import com.lion.orderplatform.inventory.infrastructure.persistence.StockMapper;
import com.lion.orderplatform.inventory.testsupport.H2Db;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 对账端到端（H2 真实 SQL）：DB 权威库存（分桶模式取桶之和）vs Redis 缓存值。
 */
class ReconcileStockH2Test {

    private static H2Db db;
    private static StockGatewayImpl stockGateway;
    private static ReconcileGatewayImpl reconcileGateway;
    private static StockCacheGateway cacheGateway;

    private ReconcileStockCmdExe exe;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("inventory_reconcile_h2")
                .registerMappers(StockMapper.class, StockBucketMapper.class, ReconcileDiffMapper.class)
                .runScript("h2/schema.sql");
        stockGateway = new StockGatewayImpl(db.mapper(StockMapper.class), db.mapper(StockBucketMapper.class));
        reconcileGateway = new ReconcileGatewayImpl(db.mapper(ReconcileDiffMapper.class));
        cacheGateway = mock(StockCacheGateway.class);
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        db.exec("DELETE FROM t_reconcile_diff");
        db.exec("DELETE FROM t_stock_bucket");
        db.exec("DELETE FROM t_stock");
        // SKU 1：单行模式，可用 10
        db.exec("INSERT INTO t_stock (sku_id, sku_name, total_stock, available_stock, bucket_count, version, updated_at) "
                + "VALUES (1, 'A', 10, 10, 0, 0, CURRENT_TIMESTAMP)");
        // SKU 2：分桶模式 2 桶 (7 + 5 = 12)，单行 available_stock 已过时(20)应被忽略
        db.exec("INSERT INTO t_stock (sku_id, sku_name, total_stock, available_stock, bucket_count, version, updated_at) "
                + "VALUES (2, 'B', 20, 20, 2, 0, CURRENT_TIMESTAMP)");
        db.exec("INSERT INTO t_stock_bucket (sku_id, bucket_no, available_stock) VALUES (2, 0, 7), (2, 1, 5)");
        exe = new ReconcileStockCmdExe(stockGateway, cacheGateway, reconcileGateway);
    }

    private Map<String, Object> diffRow(String skuId) {
        return db.query("SELECT expected, actual, diff, status FROM t_reconcile_diff WHERE biz_type='STOCK' AND biz_id='" + skuId + "'").get(0);
    }

    @Test
    @DisplayName("对账：发现差异 -> OPEN；恢复 -> RESOLVED；再次差异 -> 重新 OPEN 且仅一条记录")
    void reconcile_lifecycle_withBucketedStock() {
        // SKU1 差异（DB 10 vs Redis 15），SKU2 一致（桶之和 12 == Redis 12）
        when(cacheGateway.readAvailable(1L)).thenReturn(15L);
        when(cacheGateway.readAvailable(2L)).thenReturn(12L);
        exe.execute();

        assertEquals(1, db.count("SELECT COUNT(*) FROM t_reconcile_diff"));
        Map<String, Object> row = diffRow("1");
        assertEquals(10L, ((Number) row.get("expected")).longValue());
        assertEquals(15L, ((Number) row.get("actual")).longValue());
        assertEquals(-5L, ((Number) row.get("diff")).longValue());
        assertEquals("OPEN", row.get("status"));

        // Redis 恢复一致 -> RESOLVED
        when(cacheGateway.readAvailable(1L)).thenReturn(10L);
        exe.execute();
        assertEquals("RESOLVED", diffRow("1").get("status"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_reconcile_diff"));

        // 再次差异 -> 仍一条记录，重新 OPEN，actual 更新
        when(cacheGateway.readAvailable(1L)).thenReturn(8L);
        exe.execute();
        Map<String, Object> reopened = diffRow("1");
        assertEquals("OPEN", reopened.get("status"));
        assertEquals(8L, ((Number) reopened.get("actual")).longValue());
        assertEquals(2L, ((Number) reopened.get("diff")).longValue());
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_reconcile_diff"));
    }
}

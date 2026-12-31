package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.order.infrastructure.persistence.OrderArchiveGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderArchiveMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderItemMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogMapper;
import com.lion.orderplatform.order.testsupport.H2Db;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 归档任务测试（H2 真实 SQL）：只搬「终态 + 超过保留期」的订单；明细一起搬；
 * 重复执行幂等；单批在一个事务里（失败整批回滚）。
 */
class ArchiveOrdersCmdExeTest {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private H2Db db;
    private OrderArchiveGatewayImpl gateway;
    private ArchiveOrdersCmdExe exe;

    @BeforeEach
    void setUp() {
        db = H2Db.start("archive_" + UUID.randomUUID().toString().replace("-", ""))
                .registerMappers(OrderMapper.class, OrderItemMapper.class, OrderStatusLogMapper.class, OrderArchiveMapper.class)
                .runScript("h2/schema.sql");
        gateway = new OrderArchiveGatewayImpl(db.mapper(OrderArchiveMapper.class));
        exe = new ArchiveOrdersCmdExe(gateway, 90, 500, 20);
    }

    @AfterEach
    void tearDown() {
        if (db != null) {
            db.close();
        }
    }

    private void insertOrder(String orderNo, long id, String status, LocalDateTime updatedAt) {
        db.exec("INSERT INTO t_order (id, order_no, user_id, total_amount, original_amount, discount_amount, refunded_amount, "
                + "status, expire_at, created_at, updated_at) VALUES (" + id + ", '" + orderNo + "', 1001, 1000, 1000, 0, 0, '"
                + status + "', TIMESTAMP '" + updatedAt.plusMinutes(30).format(FMT) + "', TIMESTAMP '"
                + updatedAt.format(FMT) + "', TIMESTAMP '" + updatedAt.format(FMT) + "')");
    }

    private void insertItem(String orderNo, long id) {
        db.exec("INSERT INTO t_order_item (id, order_no, sku_id, sku_name, price, qty, discount_amount) VALUES ("
                + id + ", '" + orderNo + "', 1001, 'iPhone', 5900, 1, 100)");
    }

    @Test
    @DisplayName("只归档超期的终态订单，明细一起搬；未到期与非终态留下")
    void archivesOnlyOldTerminalOrders() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime old = now.minusDays(100);
        LocalDateTime recent = now.minusDays(10);
        insertOrder("O01-1", 1L, "COMPLETED", old);
        insertItem("O01-1", 11L);
        insertItem("O01-1", 12L);
        insertOrder("O02-2", 2L, "CANCELLED", old);
        insertItem("O02-2", 21L);
        insertOrder("O03-3", 3L, "REFUNDED", old);
        insertOrder("O04-4", 4L, "COMPLETED", recent);      // 未到保留期
        insertOrder("O05-5", 5L, "PAID", old);                // 非终态
        insertOrder("O06-6", 6L, "PENDING_PAYMENT", old);     // 非终态

        int moved = exe.execute();

        assertEquals(3, moved);
        assertEquals(3, db.count("SELECT COUNT(*) FROM t_order"));
        assertEquals(3, db.count("SELECT COUNT(*) FROM t_order_archive"));
        assertEquals(3, db.count("SELECT COUNT(*) FROM t_order_item_archive"));
        assertEquals(3, db.count("SELECT COUNT(*) FROM t_order WHERE order_no IN ('O04-4','O05-5','O06-6')"));
        assertEquals(0, db.count("SELECT COUNT(*) FROM t_order_item WHERE order_no IN ('O01-1','O02-2')"));
        assertEquals(2, db.count("SELECT COUNT(*) FROM t_order_item_archive WHERE order_no = 'O01-1'"));
        // 归档表保留了原始金额与状态
        assertEquals("COMPLETED", db.query("SELECT status FROM t_order_archive WHERE order_no = 'O01-1'").get(0).get("status"));
        assertEquals(1000L, db.singleLong("SELECT total_amount FROM t_order_archive WHERE order_no = 'O01-1'"));
    }

    @Test
    @DisplayName("重复执行归档任务：第二次搬 0 单，归档记录不重复")
    void repeatedRunIsIdempotent() {
        insertOrder("O01-1", 1L, "COMPLETED", LocalDateTime.now().minusDays(100));
        insertItem("O01-1", 11L);

        assertEquals(1, exe.execute());
        assertEquals(0, exe.execute());
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order_archive"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order_item_archive"));
    }

    @Test
    @DisplayName("单轮最多处理 max-batches 批（每批 batch-size 单）")
    void respectsBatchAndMaxBatches() {
        LocalDateTime old = LocalDateTime.now().minusDays(100);
        for (int i = 1; i <= 5; i++) {
            insertOrder("O0" + i + "-" + i, i, "CANCELLED", old);
        }
        // 每批 2 单，一轮最多 1 批 → 只搬 2 单
        ArchiveOrdersCmdExe limited = new ArchiveOrdersCmdExe(gateway, 90, 2, 1);
        assertEquals(2, limited.execute());
        assertEquals(3, db.count("SELECT COUNT(*) FROM t_order"));
        // 再跑余下的（每批 2 单、最多 20 批）→ 3 单（2 + 1，第二批不足 batchSize 即停）
        assertEquals(3, exe.execute());
        assertEquals(0, db.count("SELECT COUNT(*) FROM t_order"));
    }

    @Test
    @DisplayName("同一事务：归档写入冲突时整批回滚（主表数据不丢）")
    void rollbackWhenArchiveInsertFails() {
        LocalDateTime old = LocalDateTime.now().minusDays(100);
        insertOrder("O01-1", 1L, "COMPLETED", old);
        insertItem("O01-1", 11L);
        // 预置一条同 order_no 的归档记录 → insert into archive 触发唯一键冲突
        db.exec("INSERT INTO t_order_archive (id, order_no, user_id, total_amount, original_amount, discount_amount, "
                + "refunded_amount, status, expire_at, created_at, updated_at, archived_at) VALUES (999, 'O01-1', 1001, 1000, 1000, 0, 0, "
                + "'COMPLETED', TIMESTAMP '" + old.plusMinutes(30).format(FMT) + "', TIMESTAMP '" + old.format(FMT) + "', TIMESTAMP '"
                + old.format(FMT) + "', TIMESTAMP '" + old.format(FMT) + "')");

        assertThrows(RuntimeException.class, () -> db.inTx(() -> gateway.archiveBatch(LocalDateTime.now().minusDays(90), 500)));

        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order WHERE order_no = 'O01-1'"), "order must stay in main table after rollback");
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order_item WHERE order_no = 'O01-1'"), "items must stay after rollback");
        assertTrue(db.count("SELECT COUNT(*) FROM t_order_archive") >= 1);
    }
}
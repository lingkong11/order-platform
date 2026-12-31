package com.lion.orderplatform.order.query;

import com.lion.orderplatform.order.app.dto.ListOrdersCursorQry;
import com.lion.orderplatform.order.app.dto.OrderCursorPage;
import com.lion.orderplatform.order.app.executor.query.ListOrdersCursorQryExe;
import com.lion.orderplatform.order.infrastructure.persistence.OrderGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderItemMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogMapper;
import com.lion.orderplatform.order.testsupport.H2Db;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 深分页对比（H2 真实 SQL + 索引）：同样 3000 行、每页 20 条，对比 offset 分页与游标（seek）分页
 * 的正确性（不重不漏）与耗时；并把总耗时与深页耗时打印到日志（[DEEP-PAGE]）。
 *
 * <p>注意：H2 是内存库、数据量小（3000 行），耗时差异只能说明趋势；
 * 真正的量级差异要在 MySQL 百万行表上 EXPLAIN 验证（见 docs/perf.md）。</p>
 */
class DeepPaginationTest {

    private static final int ROWS = 3000;
    private static final int PAGE = 20;
    private static final long USER_ID = 1001L;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private static H2Db db;
    private static ListOrdersCursorQryExe cursorExe;

    @BeforeAll
    static void init() {
        db = H2Db.start("deep_pagination")
                .registerMappers(OrderMapper.class, OrderItemMapper.class, OrderStatusLogMapper.class)
                .runScript("h2/schema.sql");
        OrderGatewayImpl gateway = new OrderGatewayImpl(db.mapper(OrderMapper.class), db.mapper(OrderItemMapper.class),
                new OrderStatusLogGatewayImpl(db.mapper(OrderStatusLogMapper.class)));
        cursorExe = new ListOrdersCursorQryExe(gateway);

        LocalDateTime base = LocalDateTime.of(2026, 12, 31, 12, 0, 0);
        List<String> values = new ArrayList<>();
        for (int i = 0; i < ROWS; i++) {
            long id = 100_000L + i;
            LocalDateTime createdAt = base.minusSeconds(i); // i=0 最新
            values.add("(" + id + ",'O07-" + id + "'," + USER_ID + ",100,100,0,0,'PAID',TIMESTAMP '"
                    + createdAt.plusMinutes(30).format(FMT) + "',TIMESTAMP '" + createdAt.format(FMT)
                    + "',TIMESTAMP '" + createdAt.format(FMT) + "')");
            if (values.size() == 500 || i == ROWS - 1) {
                db.exec("INSERT INTO t_order (id, order_no, user_id, total_amount, original_amount, discount_amount, "
                        + "refunded_amount, status, expire_at, created_at, updated_at) VALUES " + String.join(",", values));
                values.clear();
            }
        }
    }

    @AfterAll
    static void close() {
        if (db != null) {
            db.close();
        }
    }

    @Test
    @DisplayName("offset 分页与游标分页结果完全一致（3000 行、150 页，不重不漏）")
    void offsetAndCursorReturnSameSequence() {
        // --- offset 分页（JDBC 原生 SQL，等价于 MyBatis 的 LIMIT offset, size）---
        List<String> offsetOrderNos = new ArrayList<>();
        long offsetTotalNanos = 0;
        long offsetDeepNanos = 0;
        int pages = (ROWS + PAGE - 1) / PAGE;
        for (int p = 0; p < pages; p++) {
            long start = System.nanoTime();
            List<Map<String, Object>> rows = db.query("SELECT order_no FROM t_order WHERE user_id = " + USER_ID
                    + " ORDER BY created_at DESC, id DESC LIMIT " + PAGE + " OFFSET " + (p * PAGE));
            long cost = System.nanoTime() - start;
            offsetTotalNanos += cost;
            if (p == pages - 1) {
                offsetDeepNanos = cost;
            }
            for (Map<String, Object> row : rows) {
                offsetOrderNos.add(String.valueOf(row.get("order_no")));
            }
        }

        // --- 游标分页（ListOrdersCursorQryExe → OrderGatewayImpl.listByUserAfter）---
        List<String> cursorOrderNos = new ArrayList<>();
        long cursorTotalNanos = 0;
        long cursorDeepNanos = 0;
        String cursor = null;
        int cursorPages = 0;
        while (true) {
            long start = System.nanoTime();
            OrderCursorPage page = cursorExe.execute(new ListOrdersCursorQry(USER_ID, cursor, PAGE));
            long cost = System.nanoTime() - start;
            cursorTotalNanos += cost;
            cursorPages++;
            page.items().forEach(i -> cursorOrderNos.add(i.orderNo()));
            if (!page.hasMore()) {
                break;
            }
            cursor = page.nextCursor();
            assertTrue(cursorPages <= pages + 1, "cursor paging should terminate");
        }

        assertEquals(ROWS, offsetOrderNos.size());
        assertEquals(offsetOrderNos, cursorOrderNos, "cursor pages must match offset pages exactly");
        assertEquals(new HashSet<>(offsetOrderNos).size(), ROWS, "no duplicates");
        assertEquals(pages, cursorPages);

        // 深页（最后一页，offset 2980）耗时：游标分页单页耗时取翻到最后一页时的那次
        cursorDeepNanos = timeSingleCursorPageAt(pages - 1);

        System.out.printf("[DEEP-PAGE] rows=%d page=%d | offset: total=%dms deepPage(offset=%d)=%dms | cursor: total=%dms deepPage=%dms%n",
                ROWS, PAGE, offsetTotalNanos / 1_000_000, ROWS - PAGE, offsetDeepNanos / 1_000_000,
                cursorTotalNanos / 1_000_000, cursorDeepNanos / 1_000_000);
    }

    /** 翻到第 pageIndex 页（从 0 开始），返回该页单次查询耗时（纳秒）。 */
    private long timeSingleCursorPageAt(int pageIndex) {
        String cursor = null;
        for (int p = 0; p <= pageIndex; p++) {
            long start = System.nanoTime();
            OrderCursorPage page = cursorExe.execute(new ListOrdersCursorQry(USER_ID, cursor, PAGE));
            long cost = System.nanoTime() - start;
            if (p == pageIndex) {
                return cost;
            }
            cursor = page.nextCursor();
        }
        throw new IllegalStateException("page not reached");
    }
}
